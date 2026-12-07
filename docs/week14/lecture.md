# Week 14 lecture — F2: Complete Data Workflow

Week 13 made the data readable: paged list, filter, detail, three MySQL
tables and a join view. Week 14 closes the loop — the browser can now create,
edit and delete records, and one action changes **two** tables or neither.

The interesting part is not the forms. It is the rule behind them:

> `employee.salary` and `salary_changes` must never disagree.
> Week 13 proved that with `v_employee_salary.drift`; week 14 has to keep it
> true while users are writing.

---

## 1. The API surface after this week

| Method | Path | Purpose | Success | Failure |
| --- | --- | --- | --- | --- |
| `GET` | `/api/employees` | paged list, filter by department | `200` page | `400` bad page/sort |
| `GET` | `/api/employees/{id}` | one employee | `200` | `404` |
| `POST` | `/api/employees` | create + opening `HIRE` ledger row | `201` + `Location` | `400`, `409` duplicate code |
| `PUT` | `/api/employees/{id}` | edit details (**not** salary) | `200` | `400`, `404`, `409` |
| `DELETE` | `/api/employees/{id}` | delete when no post-hire history | `204` | `404`, `409` |
| `GET` | `/api/employees/{id}/salary-changes` | ledger, newest first | `200` array | `404` |
| `POST` | `/api/employees/{id}/salary-changes` | update salary + append ledger row | `201` | `400`, `404`, `409` |
| `GET/POST/PUT/DELETE` | `/api/departments…` | same shape as week 10–13 | `200/201/204` | `400`, `404`, `409` |

`POST /salary-changes` is the week's required atomic workflow. Everything else
exists to make it usable from a browser.

---

## 2. Three request bodies, three jobs

There is one `Employee` entity but three DTOs. Splitting them is what keeps the
ledger honest.

| DTO | Used by | Contains | Deliberately missing |
| --- | --- | --- | --- |
| `EmployeeRequestDTO` | `POST /api/employees` | code, names, title, **starting salary**, hire date, status, department | — |
| `EmployeeUpdateDTO` | `PUT /api/employees/{id}` | code, names, title, hire date, status, department | **salary** |
| `SalaryChangeRequestDTO` | `POST /salary-changes` | `amountChange`, `reason` | salary itself — the server computes it |

### `PUT`, not `PATCH`

Both methods update a row; they differ in what the body promises.

- `PUT` means "this body is the complete new state of the updatable fields".
  Every field the client may change must be present; a missing field is treated
  as the new value, not as "leave it alone".
- `PATCH` means "here are the fields that changed, leave the rest untouched".

This API uses `PUT`: `EmployeeUpdateDTO` requires code, names, title, hire date,
status and department, and the form always sends all six. Salary is excluded
from the DTO entirely, so it is not part of the representation at all — the
server cannot be tricked into changing pay through an edit. If the API later
advertised `PATCH`, the DTO would need optional fields plus a rule for
distinguishing "absent" from "null"; we avoid that complexity because the form
always has all the values.

Why salary is not editable through `PUT`:

- A plain edit would change `employee.salary` without adding a ledger row, so
  `SUM(amount_change)` would stop matching and `drift` would go non-zero.
- Money has one door: the ledger endpoint. That endpoint writes both values in
  one transaction.

The same reasoning explains why `HIRE` is rejected by hand:

```java
if (request.reason() == SalaryChangeReason.HIRE) {
    throw new InvalidSalaryChangeException(
            "HIRE is recorded automatically when the employee is created and cannot be posted");
}
```

`HIRE` is the opening balance, not a user action. The UI offers the other four
reasons: `RAISE`, `BONUS`, `DEDUCTION`, `ADJUSTMENT`.

---

## 3. The atomic workflow

`EmployeeService.applySalaryChange` is the whole requirement in one method:

```java
@Transactional
public SalaryChangeResponseDTO applySalaryChange(Long employeeId, SalaryChangeRequestDTO request) {
    Employee employee = getEmployeeForUpdate(employeeId);  // read + row lock

    if (request.reason() == SalaryChangeReason.HIRE) {
        throw new InvalidSalaryChangeException("...");    // 400, nothing written
    }
    BigDecimal amount = request.amountChange();
    if (amount.signum() == 0) {
        throw new InvalidSalaryChangeException("amountChange must not be zero");
    }

    BigDecimal nextSalary = employee.getSalary().add(amount);
    if (nextSalary.signum() < 0) {
        throw new SalaryConflictException("Salary would drop below 0...");
    }

    employee.setSalary(nextSalary);                        // write 1 (cached total)
    SalaryChange saved = salaryChangeRepository.save(       // write 2 (audit row)
            new SalaryChange(employee, amount, request.reason()));

    return toResponse(saved, nextSalary);
}
```

What `@Transactional` actually buys here:

1. Spring opens **one** database transaction (one connection) around the method.
2. Both writes happen inside it. Hibernate may send the `UPDATE` and `INSERT`
   at commit time, in either order — it does not matter, because they succeed
   or fail together.
3. An unchecked exception (the two above, or a database error) marks the
   transaction rollback-only. The `UPDATE` is undone even if it was already sent.
4. A checked exception would **not** roll back by default. That is why these are
   `RuntimeException` subclasses, and why the handler maps them to 4xx instead
   of letting a half-finished state escape.

Two pitfalls worth knowing now:

- `@Transactional` only works when the call goes through the Spring proxy. A
  private method, or `this.applySalaryChange(...)`, bypasses it.
- The exception must leave the method. Catching it and returning normally would
  commit the first write.

### Concurrency: the transaction is atomic, but not isolated

`@Transactional` guarantees "both writes or neither". It does **not** stop two
transactions from reading the same row at the same time:

```
A reads 43650 -> writes 44650, ledger +1000 -> commit
B reads 43650 -> writes 44650, ledger +1000 -> commit
```

Both ledger rows exist, but the second `UPDATE` overwrote the first with the
same number it read. Salary stays 44650 while the ledger says 45650, so
`drift` becomes `-1000`. Atomicity without isolation still corrupts data.

The fix is a row lock, declared on a dedicated repository method:

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select e from Employee e where e.id = :id")
Optional<Employee> findByIdForUpdate(@Param("id") Long id);
```

- `PESSIMISTIC_WRITE` makes Hibernate emit `SELECT ... FOR UPDATE`. MySQL locks
  that row until the transaction ends, so B's `SELECT` waits.
- Inside `@Transactional`, the lock is held from that read until commit or
  rollback. Outside a transaction it would be released immediately, so these
  annotations only make sense together.
- The `@Query` is needed because Spring cannot derive a query from
  `findByIdForUpdate` — `ForUpdate` is not an entity field. JPQL uses entity and
  field names, not table and column names.
- A separate method keeps the lock off `findAll` and `findById`; locking every
  read would serialize the whole application for no benefit.
- `delete()` uses the same locked lookup, so a salary change cannot commit
  between the "has history?" check and the `DELETE`.

The trade-off: the second request waits a few milliseconds. The alternative,
optimistic locking (`@Version`), lets both proceed and returns `409` to the
loser, but needs an extra column and a retry in the UI. For one short
read-add-write, pessimistic is less code.

Evidence: `evidence/concurrency-sql.txt` sends two `+1000` requests in parallel.
They answer `44650.00` and `45650.00` (the second waited, then read the first
value), the ledger holds both rows, and `drift` stays `0.00` for the whole
table.

### Proving the rollback

Evidence `08-rollback-api.png` was captured with a temporary
`throw new IllegalStateException(...)` between the two writes. The response was
`500`, the browser showed "An unexpected error occurred", and the database
still had `salary = 43650.00` and one ledger row for employee 5. The throw was
removed immediately after the capture; the final build does not contain it.
The SQL before/after transcript is in `evidence/rollback-sql.txt`.

---

## 4. The delete guard

`salary_changes.employee_id` is a foreign key, so deleting an employee with
rows fails at the database level. Week 13 let that surface as a 500-style error.
Week 14 checks first and answers `409` with a sentence a user can act on:

```java
if (salaryChangeRepository.existsByEmployeeIdAndReasonNot(id, SalaryChangeReason.HIRE)) {
    throw new EmployeeHasSalaryChangesException(
            "Employee " + id + " has salary history after hiring and cannot be deleted");
}
```

The subtle part is `reasonNot(HIRE)`:

- Every employee gets one opening `HIRE` row at creation. If that counted as
  "history", no employee could ever be deleted and the CRUD requirement would
  be impossible.
- Once a raise, bonus or deduction exists, the employee is audit history.
  Deleting them would orphan the story of how their pay moved.
- Creation is a two-write transaction too: `employee` + opening `HIRE` row.

So the rule is: **delete is allowed only while the salary has never changed
after hiring.** `reset.sql` clears test data; the ledger is never rewritten.

---

## 5. Frontend: one mutation path

Every write sends JSON and every failure has the same shape, so `api.js` has a
single helper instead of four copies of `fetch`:

```js
const created = await sendJson("POST", "/api/employees", payload);
// throws ApiError with .status and .errors on 400/404/409/500
```

`sendJson` does four things:

1. Sends `Content-Type: application/json` and `Accept: application/json`.
2. Treats `204` as success with no body (the DELETE case).
3. Parses the error body into an `ApiError` that keeps `status`.
4. Copies `errors[]` onto the error object so the form can highlight fields.

Validation mapping is data, not `if` chains:

```js
const EMPLOYEE_ERROR_IDS = {
  empCode: "#error-empCode",
  firstName: "#error-firstName",
  salary: "#error-salary",
  // ...
};
```

A `400` whose body contains `errors[]` writes each message under its input and
sets `aria-invalid="true"`. Any other failure (404, 409, 500, network) writes one
sentence in the form's status line. Both use `textContent`; there is no
`innerHTML` anywhere in the frontend, so a message from the server cannot inject
markup.

### One request per button

`await` pauses the handler, not the page. A user can click **Create** twice
while the first `POST` is still in flight, and both requests reach the server:

- employee create: the second request hits the unique `emp_code` constraint and
  answers `409` — after the first one already succeeded, so the user sees an
  error for a successful action;
- salary change: there is no unique constraint, so a double click applies the
  raise **twice**.

So every write button goes through one helper:

```js
async function withPending(button, task) {
  if (button.disabled) return undefined; // second click does nothing
  button.disabled = true;
  try {
    return await task();                 // wait for the request
  } finally {
    button.disabled = false;             // success, 4xx and network error
  }
}
```

Two details matter. `finally` is why a validation error still leaves the form
usable. And it must be `return await task()`, not `return task()`: returning the
promise does not wait for it, so `finally` would re-enable the button while the
request is still running.

This is a usability guard, not a security control — a direct API client can
still send the request twice. Data correctness is protected by the row lock
below and by the database constraints.

### Paging after a delete

The list is fetched with `page` and `size`. Deleting the last row on the last
page leaves `page` pointing past the end, so the next fetch returns an empty
`content` array and the user sees a blank table with a pager that says
"Page 4 of 3".

The reload compares the requested page with the page count in the response:

```js
const maxPage = Math.max(0, totalPages - 1);
if (state.page > maxPage) {
  state.page = maxPage;
  return loadEmployees();   // one extra fetch, then render
}
```

Moving to the last valid page keeps the filter and any surrounding context,
which is friendlier than resetting to page 1. Evidence
`evidence/pager-clamp.txt` starts on page 3 of 3, deletes five records until
only 10 remain, and the list lands on page 2 of 2 with rows 6–9 and 12.

### Two UI details that were bugs first

1. **Duplicate object keys.** The element map had two properties named `status`
   — the list status paragraph and the employment-status select. The second
   silently replaced the first, so the list status text was written *into the
   select*, and every create/edit sent `"status": ""`. The API correctly
   rejected it as malformed JSON. Renamed to `listStatus` and `employmentStatus`.
2. **Hidden required input.** In edit mode the starting-salary field is hidden
   because salary is not part of `PUT`. It still had `required`, and a hidden
   required control blocks native form submission ("not focusable"). The fix is
   to toggle `salary.required` together with the visibility.

Both are the kind of defect that only appears in a real browser; the API tests
could not see them.

### State after a write

- Create: the list is sorted by id ascending, so a new employee lands on the
  last page. The UI jumps to that page, highlights the row, and clears a
  department filter that would hide it.
- Update: the list refreshes, and the detail panel reloads if it shows that id.
- Delete: detail panel clears, list reloads from page 0.
- Salary change: detail and list both reload, so the row and the panel show the
  same new number as the API returned.

---

## 6. Error model

| Status | Meaning here | Body |
| --- | --- | --- |
| `400` | validation failed, zero amount, manual `HIRE`, unparsable JSON, bad parameter | `{"status":400,"message":"Validation failed","errors":[{"field":"empCode","message":"empCode must be 3 to 5 characters"}]}` |
| `404` | unknown employee, department or route | `{"status":404,"message":"Employee not found with id: 9999",...}` |
| `409` | duplicate code/name, salary below zero, employee still has history | `{"status":409,"message":"Salary would drop below 0. Current salary is 43650.00",...}` |
| `500` | unexpected failure; transaction rolled back | `{"status":500,"message":"An unexpected error occurred",...}` |

`409` is the right code for "this request is valid but the resource is in a
state that refuses it". A negative salary and a delete-with-history are not
syntax errors.

---

## 7. What the contract tests cover now

The Newman collection grew from 23 requests / 55 assertions to **28 / 73**.
Added cases:

| Case | Expectation |
| --- | --- |
| Salary history after create | one row, `reason = HIRE`, amount equals starting salary |
| Apply raise | `201`, `Location`, `currentSalary` moved by the amount |
| Change on unknown employee | `404` |
| Deduction below zero | `409` |
| Zero amount | `400` |
| Manual `HIRE` | `400` |
| Delete employee with post-hire history | `409` |
| `PUT` without salary | salary unchanged |

The collection still assumes an **empty** employee table (fixed codes and ids).
`reset.sql` empties the two data tables and removes any department a previous
run created; `seed.sql` restores the demo rows afterwards.

---

## 8. Evidence map

| File | Shows |
| --- | --- |
| `01-validation.png` | two field messages under the inputs, sent by the API |
| `02-created.png` | created row on the last page, highlighted |
| `03-edited.png` | detail and list showing the new job title after `PUT` |
| `04-salary-change.png` | `RAISE` applied, salary `$43,500.00` in row and panel |
| `05-delete-guard.png` | `409` sentence in the form after deleting an employee with history |
| `06-departments.png` | department created, renamed, and used as a filter with an empty state |
| `07-delete-ok.png` | an employee with only the opening row deleted (`204`) |
| `08-rollback-api.png` | forced failure, `500` shown, salary and ledger unchanged |
| `rollback-sql.txt` | the SQL before/after the forced failure |

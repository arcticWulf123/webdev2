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
    Employee employee = getEmployee(employeeId);          // read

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

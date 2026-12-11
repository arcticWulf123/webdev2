# Week 18 lecture - defending the cumulative system

Weeks 13 to 17 added features one release at a time. Week 18 does not add much
code; it asks whether the finished system can be explained, demonstrated and
defended end to end.

> Could you show this to a reviewer, break it on purpose, and prove that it failed
> the way you said it would?

That is the whole exercise. The four documents in this folder, the video and the
`evidence/` transcripts are the answer.

---

## 1. Identity and topology

One request path, three layers, and a database account that is deliberately weak:

```text
browser (vanJS, static/index.html)
   |  same origin, session cookie + CSRF token
   v
Spring Boot 4.1.1  (app name: finals-hr-catalog, port 8083)
   |  JDBC, account wk17_runtime
   v
MySQL 9.7.2 at 127.0.0.1:3307, schema infoman1_week17_source
```

Four things about that picture matter:

1. **Same origin.** The frontend is not a separate dev server. `static/index.html`
   is served by Spring Boot, so there is no CORS exception and no second origin to
   trust. `config.js` sets `window.API_BASE = ""`, which means "same place I came
   from".
2. **The browser holds a session, not credentials.** Login posts to
   `/api/auth/login`; Spring Security creates a session and rotates its id.
3. **The app connects as `wk17_runtime`, not root.** That account has no DDL and
   cannot rewrite the salary ledger.
4. **The database is the only durable store.** Nothing important lives in a Java
   map, which is why a restart is a meaningful test rather than a formality.

The schema revision is `wk17-1` and the table names are shared with the INFOMAN1
release bundle, so the database half and the application half describe the same
objects.

---

## 2. One request, traced

`GET /api/employees` is the best request to follow because it touches every
layer without writing anything.

| Step | Where | What happens |
| --- | --- | --- |
| 1 | Browser | `api.js` calls `GET /api/employees?page=0&size=5&department=1` with the session cookie |
| 2 | `security/SecurityConfig.java` | `/api/**` requires authentication; missing session gives `401` JSON from `JsonAuthEntryPoint` |
| 3 | `controller/EmployeeController.java:44` | the query parameters are bound and validated |
| 4 | `service/EmployeeService.java` | read-only `@Transactional`; paging and optional department filter |
| 5 | `repository/EmployeeRepository.java` | Spring Data query, no N+1 loading because the department is fetched with the row |
| 6 | MySQL | `SELECT ... FROM employee WHERE department_id = ? LIMIT ? OFFSET ?` |
| 7 | `dto/EmployeeResponseDTO.java` | entity to response mapping, no lazy entity leaks into JSON |
| 8 | Browser | renders rows, page count and the department name |

Three safeguards are visible in that trace:

- Nothing entity-shaped is returned directly, so a future column cannot leak by
  accident.
- `spring.jpa.open-in-view=false` means the session is closed before the response
  is rendered. Lazy loading in the view layer would fail here, loudly, instead of
  in production.
- `@Transactional(readOnly = true)` is not decoration: it lets the driver and the
  database treat the transaction as read-only work.

The write path adds three more steps: `@PreAuthorize("hasRole('MANAGER')")` on the
controller method, a pessimistic `SELECT ... FOR UPDATE` on the employee row
(`EmployeeRepository.java:38-40`), and a single transaction that covers the
employee update plus the ledger insert.

---

## 3. The security model, in four decisions

### 3.1 Roles are checked on the server

`EmployeeController` guards create, update, delete and salary change with
`@PreAuthorize("hasRole('MANAGER')")` (lines 62, 72, 79, 93). The frontend also
hides those controls from a reader, but hiding is a courtesy. The refusal is the
`403`, and UAT checks both so the difference is explicit.

### 3.2 `401` and `403` do not mean the same thing

| Status | Meaning | Where it comes from |
| --- | --- | --- |
| `401` | you are not signed in | `JsonAuthEntryPoint` |
| `403` | you are signed in but not allowed | `JsonAccessDeniedHandler`, or `GlobalExceptionHandler:182-190` |

Both return JSON, not an HTML login page, because the client is `fetch` rather
than a browser form post.

### 3.3 CSRF is enforced, and the proof is a status change

`SecurityConfig.java:52-57` keeps CSRF enabled with `HttpSessionCsrfTokenRepository`.
`GET /api/auth/csrf` hands the token to the page, `api.js` echoes it in the
`X-CSRF-TOKEN` header, and the login success handler rotates the session id and
the token together (lines 100-106) so a pre-login token cannot be reused.

The demonstration is two requests with the same body and the same session:

```text
POST /api/employees   cookie only, no token        -> 403  Missing or invalid CSRF token
POST /api/employees   cookie + valid token, "{}"   -> 400  validation error
```

The `403` shows the filter chain stopped the request before the controller. The
`400` shows a properly signed request reached validation. Neither request created
anything, which is the point.

### 3.4 Secrets stay out of the repository

`application.properties` reads `DB_URL`, `DB_USER`, `DB_PASSWORD`,
`SESSION_COOKIE_SECURE` from the environment. Passwords are BCrypt hashes in
`auth_user`. The release SQL files use placeholders such as
`<RUNTIME_PASSWORD>`; the real values are substituted locally and never committed.
The video names environment variables and never shows their values.

---

## 4. Transactions: the salary is a cache, the ledger is the truth

### 4.1 Why both exist

The catalogue reads salary constantly and history rarely. Reading one cached
column is cheap; summing a ledger on every list page is not. So `employee.salary`
is a cached total, and `salary_changes` is the record of how it got there:

```text
employee.salary = SUM(salary_changes.amount_change)
```

That equality is the invariant. The report view exposes `drift` -
`current_salary - ledger_total` - so a violation is one query away instead of
invisible.

The price of the cache is that every salary write must touch both places. That is
why a salary change is a single transaction, not two independent updates.

### 4.2 All-or-nothing, with a real failure

The MySQL test forces a failure **after** the first write, using a trigger:

```sql
IF NEW.amount_change = 999999.99 THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced failure after employee insert';
END IF;
```

Order matters. The employee row is inserted first, the ledger insert then fails,
and Spring rolls the transaction back. `EmployeeTransactionMySqlTest` asserts that
both the employee row and the ledger row are gone afterwards, and that the cached
salary is unchanged. A test that fails *before* the first write would prove
nothing.

### 4.3 Savepoints are a tool, not the design

A savepoint marks a position inside an open transaction. `ROLLBACK TO SAVEPOINT`
undoes only the work after it and leaves the transaction open:

```sql
START TRANSACTION;
UPDATE employee SET salary = salary + 200 WHERE id = 1;  -- survives
SAVEPOINT after_first;
UPDATE employee SET salary = salary + 300 WHERE id = 1;  -- undone
ROLLBACK TO SAVEPOINT after_first;
ROLLBACK;                                                -- discards the rest
```

The application does not use savepoints; it uses one all-or-nothing transaction.
The demo exists because the database course asks for the mechanism, and because it
makes the difference between "undo part of the work" and "undo all of the work"
concrete.

### 4.4 Concurrency and its limits

Two managers changing the same salary at once could otherwise interleave. The
service takes a pessimistic write lock on the employee row first
(`SELECT ... FOR UPDATE`), so the second transaction waits, then reads the
already-updated value.

What is **not** implemented:

- no `@Version` column, so a lost update is prevented by the row lock rather than
  by optimistic version checking;
- no retry policy for lock timeouts;
- no per-user ownership: any manager may edit any employee.

Those are honest limitations, not hidden ones. The lock is enough for this scale;
it would need revisiting for high write concurrency or offline clients.

---

## 5. Testing: what each layer can prove

```text
            browser acceptance (18 checks, real Chrome, real app, real MySQL)
        integration (2 MySQL tests: rollback, cached salary)
    API / security (13 MockMvc tests: 400/401/403/404/409, CSRF, paging)
service unit (8 mocked tests: business rules, no I/O)
```

The layers are not interchangeable. A passing service test says the rule is
correct; it cannot say the rule is reachable. A passing API test says the endpoint
is reachable and guarded; it cannot say MySQL rolls back. Only the browser run
says a person can sign in and complete the workflow.

Two deliberate choices:

- **The security suite uses the real filter chain.** Disabling security in tests
  is faster and proves nothing about roles or CSRF.
- **The transaction suite uses MySQL, not H2.** H2 does not raise `SIGNAL` the way
  MySQL does, so the failure that the test depends on would not exist there.

Defect **D19** came out of that work: a MySQL `SIGNAL` is a `DataAccessException`
but not a `DataIntegrityViolationException`, so the old handler let it through as
`500`. The fix catches the wider family and returns `409` with a reference id,
logging the SQLSTATE for support and returning no SQL text to the browser.

---

## 6. Release and restore

The install order is part of the design, not an accident of history:

```text
schema.sql -> migration -> seed.sql -> views.sql -> grants
```

Why that order:

- the schema is the contract and must fail loudly if run twice;
- the migration is additive and idempotent, so it can be applied to an existing
  database;
- the seed contains only `INSERT`, so a wrong target cannot be wiped;
- the view is code, installed from versioned SQL, so a dump never has to carry a
  `DEFINER` that does not exist on the new machine;
- grants come last, after the objects they reference.

Least privilege then makes the release meaningful:

| Account | Can | Cannot |
| --- | --- | --- |
| `wk17_runtime` | read/write `department`, `employee`; read/insert/delete `salary_changes`; read `auth_user` | `UPDATE` the ledger, DDL |
| `wk17_report` | read `v_employee_salary` | read any base table |
| `wk17_backup` | read the four tables | write anything |
| `wk17_restore` | load into an empty target | touch the source |

The restore rehearsal found a real bug: reusing the source account names on the
target silently stripped the source grants, because the grant template starts with
`REVOKE ALL`. The fix is one account pair per installed database. That is the kind
of problem that only appears when two environments are live at the same time.

A restore is proven by behaviour, not by `COUNT(*)`: the view and grants are
reinstalled from reviewed SQL, the restricted accounts are checked against
`ERROR 1142`, and the packaged application is pointed at the copy and completes a
salary change.

---

## 7. Tradeoffs you should be able to defend

| Decision | Benefit | Cost |
| --- | --- | --- |
| Cached `employee.salary` plus a ledger | fast list reads, history preserved | every write must update both atomically |
| Pessimistic row lock | simple, correct under contention | waiting transactions, no optimistic retry |
| No `@Version` column | smaller schema | lost updates prevented only while the lock is honoured |
| `ddl-auto=none` | schema comes from reviewed SQL | no automatic migration; a new column needs a migration file |
| Session cookie + CSRF | no token handling in JavaScript beyond one header | stateful server; needs sticky sessions if scaled |
| `403` for both role and CSRF | simple contract | the client cannot tell the two apart except by message |
| Local HTTP with `SESSION_COOKIE_SECURE=false` | works on `127.0.0.1` | must be `true` behind HTTPS in production |

Being able to name the cost is what separates a design decision from an accident.

---

## 8. What to carry forward

- A feature you cannot demonstrate failing is a feature you cannot claim.
- Keep the database account weaker than the application, and the application
  weaker than the user's role.
- Test the failure *after* the first write, or the rollback is untested.
- Prefer a visible consistency column to a promise that data is consistent.
- Make the destructive path explicit and name-guarded.
- Record evidence as text you can diff, not only as screenshots.
- State limitations in the same document as the claims; reviewers trust the
  combination.

The application, the database release and the evidence all describe the same
revision. That is what "final" means here.

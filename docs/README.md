# Employee Directory API — Postman collection

`employee-directory.postman_collection.json` covers every endpoint plus the error paths
(400, 404, 409), pagination and department filtering.

## Import

1. Postman → **Import** → select `docs/employee-directory.postman_collection.json`.
2. The collection defines `baseUrl` = `http://localhost:8080`. Change it in the collection
   **Variables** tab if your app runs elsewhere.

## Run

The collection creates its own department and three employees and deletes them at the end,
so it needs an **empty employee table**. The project persists to MySQL, which does not reset
on restart, so empty the two data tables first:

```sql
-- in an interactive mysql client connected to infoman1_week8
source docs/week13/reset.sql
```

`reset.sql` keeps the seven Week 8 departments: they are reference data, and the
collection adds its own `Logistics` department on top.

Start the app:

```powershell
$env:DB_PASSWORD="<your-password>"
.\mvnw.cmd spring-boot:run
```

Then either press **Run** on the collection in Postman, or use Newman:

```powershell
npx newman run docs/employee-directory.postman_collection.json --env-var baseUrl=http://localhost:8080
```

Expected: 28 requests, 73 assertions, 0 failures.

Restore the demo rows afterwards with `source docs/week13/seed.sql`.

The collection deliberately leaves one employee behind: it applies a raise to
`EMP01` and then proves the delete guard returns `409`, so that employee still
has salary history when the run ends. Its department therefore cannot be
deleted either. `reset.sql` clears both — and any test department — before the
next run, which is why it runs **first**.

## Week 13 documents

| File | Contents |
| --- | --- |
| `docs/week13/lecture.md` | Baseline audit, architecture and data flow, endpoint contract table, origins/CORS/DTO boundaries, one DevTools diagnosis |
| `docs/week13/checkpoint.md` | Requirement → feature → test table, setup commands, versions, test log, known defects, change log |
| `docs/week13/schema.sql` | Rebuilds `department`, `employee`, `salary_changes` on the Week 8 database, with the foreign keys the originals lacked |
| `docs/week13/seed.sql` | 15 employees normalized from `employee_week8_backup`, plus 20 salary ledger rows (resets the tables first) |
| `docs/week13/view.sql` | Join-based view `v_employee_salary` (department + employee + salary ledger, with a `drift` integrity column) |
| `docs/week13/reset.sql` | Empties the two data tables, for running this collection |
| `docs/week13/evidence/` | Screenshots: list, detail, Network, SQL cross-check, empty state, not-found |

## Week 14 documents

| File | Contents |
| --- | --- |
| `docs/week14/lecture.md` | DTO boundaries, `PUT` vs `PATCH`, the `@Transactional` workflow, row locking, delete guard, button guard, pager clamp, browser mutation/validation pattern, error model |
| `docs/week14/checkpoint.md` | Requirement → feature → test table, API contract, test log, evidence index, defects, change log |
| `docs/week14/transaction.sql` | The same two-table workflow at SQL level, ending in `ROLLBACK` (INFOMAN1 companion) |
| `docs/week14/evidence/` | Browser CRUD and validation, delete guard, rollback, reload persistence, 404 detail, network failure/recovery, page clamp, duplicate submit, request log and concurrency transcript |

## What it proves

| Folder | Endpoints |
|---|---|
| 1. Departments | POST (201 + Location), GET list, GET by id, PUT, duplicate name (409), missing id (404) |
| 2. Employees | POST (201 + opening HIRE ledger entry), paginated list with `page/size/sort`, filter by `departmentId`, GET by id, PUT (salary not editable), GET salary history, POST salary change (201), unknown employee (404), deduction below zero (409), zero amount (400), manual HIRE (400), delete with history (409), invalid salary (400), invalid employee code (400), future hire date (400), missing id (404), delete guarded department (409) |
| 3. Cleanup | DELETE two employees that only have the opening HIRE row (204), GET deleted employee (404) |

## Week 17 documents

| File | Contents |
| --- | --- |
| `docs/week17/setup.md` | reproducible release install, app start, smoke test, backup/restore commands |
| `docs/week17/api.md` | full API reference including `/health`, roles, CSRF, errors and the `409` database-refusal contract |
| `docs/week17/user_guide.md` | task-based guide for readers and managers |
| `docs/week17/uat.md` | six executed UAT scenarios with expected/actual, evidence and limitations |
| `docs/week17/lecture.md` | release engineering, least privilege, backup/sanitize/restore and UAT theory |
| `docs/week17/checkpoint.md` | requirement -> feature -> test map, versions, evidence index and change log |
| `docs/week17/release/` | the `wk17-1` schema, seed, view, migration and sanitized grants |
| `docs/week17/evidence/` | browser screenshots/results, DB checks, dump inspection and restore transcripts |

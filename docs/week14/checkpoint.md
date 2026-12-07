# Week 14 checkpoint — F2: Complete Data Workflow

- **Repository:** https://github.com/arcticWulf123/webdev2
- **Branch:** `week14`, created from `week13` (`9d1fe39`)
- **Application root:** repository root; frontend in
  `src/main/resources/static/`
- **Persistence:** MySQL 9.7.2, schema `infoman1_week8` (H2 stays test-scope
  only)
- **Domain:** HR / payroll — `department` → `employee` → `salary_changes`

Week 14 is cumulative: everything from weeks 13 (list, filter, detail, states,
view) still works, and the branch adds write access.

---

## 1. Requirements → feature → test

| # | Requirement | Feature / file | Test | Result |
| --- | --- | --- | --- | --- |
| R1 | Create, read, update and delete the first principal resource (employees) from the browser | `static/index.html` employee form; `app.js` submit / edit / delete handlers; `POST`/`PUT`/`DELETE /api/employees` | Create `TMP01`, edit its job title, delete a fresh employee | Pass — `201`, `200`, `204`; list and detail refresh |
| R2 | CRUD on the second principal resource (departments) | Department form + list in `index.html`; `POST`/`PUT`/`DELETE /api/departments` | Create "Quality Assurance", rename to "Quality", delete | Pass — all three reflected in the dropdown |
| R3 | The relationship is selectable, not typed | `#employee-department` `<select>` filled from `GET /api/departments`; `departmentId` sent as a number | Create an employee in Support | Pass — row shows Support; 7 options + "All departments" in the filter |
| R4 | Per-field validation messages come from the API | `sendJson` keeps `errors[]`; `showFieldErrors()` maps `field` → `#error-<field>`; `aria-invalid` | Submit `empCode = "A"` and a 2030 hire date | Pass — "empCode must be 3 to 5 characters", "hireDate cannot be in the future" |
| R5 | Validation is enforced on the server, not only in HTML | `EmployeeRequestDTO` / `EmployeeUpdateDTO` bean validation; `GlobalExceptionHandler` returns `400` + `errors[]` | `POST` with a bad code, future date, negative salary; `PUT` with a duplicate code | Pass — 400 with field list; 409 for duplicates |
| R6 | An atomic workflow writes more than one record | `EmployeeService.applySalaryChange()` `@Transactional`: update `employee.salary` + insert `salary_changes` | `POST /api/employees/5/salary-changes` for `+1000 RAISE` | Pass — `201`, salary `43650.00 → 44650.00`, one new ledger row, `drift 0.00` |
| R7 | A workflow that cannot complete leaves no partial state | Same transaction; unchecked exceptions; rollback evidence | Temporary `throw` between the two writes, one request, then SQL checks | Pass — `500`, salary and ledger count unchanged (see evidence) |
| R8 | Business rules produce clear 4xx answers | `SalaryConflictException` (409), `InvalidSalaryChangeException` (400), `EmployeeHasSalaryChangesException` (409) | Deduction below zero, zero amount, manual `HIRE`, delete with history | Pass — messages: "Salary would drop below 0…", "amountChange must not be zero", "HIRE is recorded automatically…", "Employee 2 has salary history…" |
| R9 | Delete is guarded by related records | `existsByEmployeeIdAndReasonNot(id, HIRE)` before delete | Delete an employee with a raise; delete one with only the opening row | Pass — `409` and `204` respectively |
| R10 | Creating an employee also records the opening salary | `EmployeeService.create()` saves employee + `HIRE` ledger row in one transaction | New employee → `GET /salary-changes` | Pass — one row, `reason HIRE`, amount equals starting salary |
| R11 | Editing cannot silently change pay | `EmployeeUpdateDTO` has no `salary`; UI hides the field in edit mode | `PUT` with a salary property, compare before/after | Pass — property ignored, salary unchanged |
| R12 | The UI keeps its loading / empty / failure states | `setListStatus()` with `loading`, `empty`, `error`; Retry button; `setStatus` for forms | Stop the app, click Retry; IT filter | Pass — unchanged from week 13; forms show one-sentence failures |
| R13 | Rendered values are text, never HTML | Every write uses `textContent` / `document.createElement`; no `innerHTML` in `static/` | `rg "innerHTML" src/main/resources/static` | Pass — no matches |
| R14 | The contract suite covers the new workflow | `docs/employee-directory.postman_collection.json` | `npx newman run …` on an empty employee table | Pass — **28 requests, 73 assertions, 0 failures** |
| R15 | A second click cannot send a second mutation | `withPending(button, task)` in `app.js`; `disabled` checked and restored in `finally` | Three `click()` calls in one tick on *Create* and on *Apply change* | Pass — 1 `POST`, 1 employee, 1 ledger row (`evidence/duplicate-submit.txt`) |
| R16 | Simultaneous salary changes cannot lose an update | `EmployeeRepository.findByIdForUpdate` with `@Lock(PESSIMISTIC_WRITE)`; used by `applySalaryChange` and `delete` | Two parallel `+1000` requests for employee 5 | Pass — `44650.00` then `45650.00`; ledger 2 rows; `drift 0.00` |
| R17 | Deleting the last row on the last page lands on a valid page | Page clamp in `loadEmployees()` (`state.page > totalPages - 1` → refetch last page) | From page 3 of 3, delete until 10 rows remain | Pass — lands on page 2 of 2, rows 6-9 and 12 |
| R18 | The delete confirmation identifies the record | `window.confirm` uses `fullName (empCode)` | Read the dialog before confirming | Pass — "Delete Network Proof (NET01)?" |

---

## 2. Setup and run

Prerequisites and database bootstrap are the same as week 13
(`docs/week13/checkpoint.md` section 2): JDK 26, MySQL on `127.0.0.1:3307`,
`schema.sql`, `seed.sql`, `view.sql`, credentials in `DB_*` environment
variables.

```powershell
$env:DB_URL      = "jdbc:mysql://127.0.0.1:3307/infoman1_week8?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER     = "root"
$env:DB_PASSWORD = "<your-password>"

.\mvnw.cmd spring-boot:run
# http://localhost:8080/
```

Contract tests need an empty employee table, then restore the demo rows:

```powershell
$mysql = "C:\Program Files\MySQL\MySQL Server 9.7\bin\mysql.exe"
Get-Content -Raw docs\week13\reset.sql | & $mysql -h 127.0.0.1 -P 3307 -u root -p infoman1_week8
npx --yes newman run docs\employee-directory.postman_collection.json --env-var baseUrl=http://localhost:8080
Get-Content -Raw docs\week13\seed.sql | & $mysql -h 127.0.0.1 -P 3307 -u root -p infoman1_week8
```

Expected: **28 requests, 73 assertions, 0 failures**; afterwards 7 departments,
15 employees, 20 ledger rows, `MAX(ABS(drift)) = 0.00`.

The collection now leaves one extra department behind: it creates `EMP01`,
applies a raise (needed to prove the delete guard), and `EMP01` therefore
cannot be deleted at cleanup. The department still has an employee, so it
cannot be removed either. `reset.sql` removes it before the next run — that is
why reset comes **before** the collection, not after.

`docs/week14/transaction.sql` runs the same two-table workflow by hand and ends
in `ROLLBACK`; it leaves the demo rows untouched and is the INFOMAN1 companion
to the Java transaction.

---

## 3. Versions actually used

| Component | Version |
| --- | --- |
| JDK | 26.0.1 |
| Spring Boot | 4.1.1 |
| Spring Framework / Spring Data JPA / Spring TX | managed by Spring Boot 4.1.1 |
| Hibernate ORM | 7.4.5.Final |
| MySQL Server | 9.7.2 |
| MySQL Connector/J | 9.7.0 |
| H2 | 2.4.240 — `test` scope only |
| Maven Wrapper | 3.9.9 |
| Newman (via `npx`) | 6.2.3 |
| Browser used for evidence | Chrome, 1600×1000, full-page |

---

## 4. API contract after week 14

| Method | Path | Body | Success | Notes |
| --- | --- | --- | --- | --- |
| `POST` | `/api/employees` | code, names, title, salary, hire date, status, departmentId | `201` + `Location` | also writes the opening `HIRE` row |
| `PUT` | `/api/employees/{id}` | same without `salary` | `200` | salary ignored on purpose |
| `DELETE` | `/api/employees/{id}` | — | `204` | `409` when post-hire history exists |
| `GET` | `/api/employees/{id}/salary-changes` | — | `200` array | newest first, includes `currentSalary` |
| `POST` | `/api/employees/{id}/salary-changes` | `amountChange`, `reason` | `201` + `Location` | `400`/`404`/`409`; two writes, one transaction |

`amountChange` may be negative (deduction) but not zero; `reason` is one of
`RAISE`, `BONUS`, `DEDUCTION`, `ADJUSTMENT` — `HIRE` is rejected.

---

## 5. Test log — actual vs expected

| Test | Expected | Actual | Status |
| --- | --- | --- | --- |
| Newman collection, empty employee table | 73 assertions, 0 failures | 73 / 0 | Pass |
| `POST /employees/5/salary-changes` `+1000 RAISE` | `201`, salary `43650.00 → 44650.00` | `201`, `currentSalary 44650.00`, one new row | Pass |
| Salary history after the change | 2 rows, newest first | `RAISE:1000.00`, `HIRE:43650.00` | Pass |
| `v_employee_salary` after the change | `drift = 0.00` | `44650.00 / 44650.00 / 0.00` | Pass |
| Deduction below zero | `409` | "Salary would drop below 0. Current salary is 44650.00" | Pass |
| Zero amount | `400` | "amountChange must not be zero" | Pass |
| Manual `HIRE` | `400` | "HIRE is recorded automatically when the employee is created and cannot be posted" | Pass |
| Salary change for unknown id | `404` | "Employee not found with id: 999999" | Pass |
| Delete employee 2 (has a raise) | `409` | "Employee 2 has salary history after hiring and cannot be deleted" | Pass |
| Delete a freshly created employee | `204`, ledger row removed with it | `204`; `COUNT(orphans) = 0` | Pass |
| Create employee | employee row + `HIRE` row | `TMP01` id 16, one `HIRE` row of 42000.00 | Pass |
| Edit employee job title | list + detail update | "Senior QA Analyst" in both | Pass |
| `PUT` with a `salary` property | salary ignored | unchanged | Pass |
| Forced failure between the two writes | `500`, nothing committed | `500`, salary and ledger unchanged | Pass |
| Validation: `empCode = "A"`, hire date 2030 | two field messages | both shown under their inputs | Pass |
| Department create / rename / delete | `201` / `200` / `204` | all three applied; dropdown refreshed | Pass |
| Empty department filter | empty state, "Page 0 of 0" | as expected | Pass |
| Demo data after reseed | 15 employees, 20 rows, drift 0 | 15 / 20 / `0.00` | Pass |
| Double-click *Create employee* | one `201`, one row | 3 clicks → 1 `POST`, 1 `DBL01` row; salary: 3 clicks → 1 `POST`, 2 ledger rows (HIRE + BONUS) | Pass |
| Two parallel `+1000` raises (employee 5) | serialized; ledger matches salary | `44650.00` and `45650.00`; `current_salary 45650.00 = ledger_total 45650.00`, `drift 0.00` | Pass |
| Delete the last four rows on page 3 of 3, then one more record | pager moves to the last valid page | "Page 2 of 2", rows 6, 7, 8, 9, 12 | Pass |
| Reload the page after a create | the row is still there | `NET01` present after `F5`, full row text matched | Pass |
| Detail for id 9999 | clear not-found message | "No employee exists with ID 9999." (`404`) | Pass |
| Backend stopped, then *Next page* | failure state with a Retry button | "Cannot reach the server. Is the Spring Boot app running?" | Pass |
| Backend restarted, then *Retry* | list loads again | "Showing 5 of 15 employees." | Pass |

---

## 6. Evidence

All files are in `docs/week14/evidence/`.

| File | Content |
| --- | --- |
| `01-validation.png` | Employee form after a rejected submit: two messages under the fields, form-level "Please fix the highlighted fields." |
| `02-created.png` | `TMP01` created; list jumped to the last page with the new row highlighted |
| `03-edited.png` | `TMP01` edited to "Senior QA Analyst"; list and detail agree |
| `04-salary-change.png` | `RAISE +1500` applied; `$43,500.00` in the row and the detail panel |
| `05-delete-guard.png` | Deleting that employee now returns `409`; the sentence is shown in the form |
| `06-departments.png` | Department created and renamed, used as a filter, empty-state message |
| `07-delete-ok.png` | A second employee, whose salary never changed, deleted (`204`) |
| `08-rollback-api.png` | Forced failure: "An unexpected error occurred", salary still `$43,650.00` |
| `rollback-sql.txt` | SQL before/after the forced failure: salary and ledger row count unchanged |
| `12-persisted-after-reload.png` | `NET01` created, page reloaded (`F5`), row still in the list |
| `13-missing-record.png` | Detail for id 9999: "No employee exists with ID 9999." |
| `14-network-failure.png` | Backend stopped: "Cannot reach the server. Is the Spring Boot app running?" with Retry |
| `15-retry-recovered.png` | Backend restarted, Retry clicked: "Showing 5 of 15 employees." |
| `16-page-clamp.png` | After emptying page 3 of 3 the list lands on page 2 of 2 |
| `17-duplicate-submit.png` | One bonus applied after three clicks on *Apply change* |
| `network-log.txt` | Method, URL, status, request body and response body for `GET`/`POST`/`PUT`/`DELETE` through the real forms |
| `concurrency-sql.txt` | Two parallel `+1000` raises: serialized, ledger matches salary, `drift 0.00` |
| `pager-clamp.txt` | Page-by-page log of the delete sequence and the final page |
| `duplicate-submit.txt` | Click count versus request count for create and salary change |

`01`–`07` come from one browser run against the seeded database; `04` and `05`
use the same employee id so the numbers can be traced row-to-row. `12`–`17` are
later runs; every run that changed data was followed by a reseed of
`docs/week13/seed.sql`.

The network evidence is a request log written by the browser driver during those
same form interactions: method, URL, status, request body and response body.
That is the data the DevTools Network tab shows, kept as text so it can be
diffed and read without a screenshot. `PUT` and `DELETE` appear there with their
real payloads (`DELETE` returns `204` with an empty body).

### How the images were produced

Chrome 1600x1000 driven by `playwright-core`, against the running application on
`http://localhost:8080/`. Scripts are kept outside the repository
(`%TEMP%\opencode\shots\`); only their output is committed. Nothing in the
evidence contains a password, a session cookie or a connection string.

---

## 7. Known defects and limitations

| # | Item | Impact | Plan |
| --- | --- | --- | --- |
| D1 | The Newman collection requires an empty employee table | Fixed codes and ids collide with seed rows | Documented; `docs/week13/reset.sql` is the first step. Making it seed-independent is a week 16 test task |
| D4 | Pager has no "jump to page" or page-size control | Cosmetic; not required by the milestone | Not planned |
| D5 | Salaries are formatted as USD in the UI | Display-only; stored values are correct | Not planned |
| D6 | `ddl-auto=none` requires `schema.sql` before first start | A fresh clone cannot start against an empty schema | Week 17 release configuration (migrations or a documented bootstrap step) |
| D7 | Week 8 leftovers (`pet`, `student`, `course`, `enrollment`, `user`, `app_user`, `user_profile`) still exist in `infoman1_week8` | None — separate tables, never touched | Leave untouched |
| D8 | INFOMAN1 folder not created yet | Dual-course deliverable incomplete | Copy `schema.sql`, `seed.sql`, `view.sql` and `transaction.sql` |
| D9 | Resolved in week 13 | — | — |
| D10 | A pessimistic row lock serializes simultaneous salary changes for the *same* employee | The second request waits a few milliseconds; nothing is lost | Accepted for this short workflow. Optimistic locking (`@Version` + `409` + UI retry) is the alternative if waiting ever matters |

Defects D2 and D3 from the week 13 list are closed by this branch: the ledger
has an HTTP surface and employee delete is guarded.

---

## 8. INFOMAN1 link (dual-enrolled)

| File | Purpose |
| --- | --- |
| `docs/week13/schema.sql` | the three tables, keys and checks |
| `docs/week13/seed.sql` | 15 employees + 20 ledger rows |
| `docs/week13/view.sql` | `v_employee_salary` join view with `drift` |
| `docs/week14/transaction.sql` | the atomic workflow at SQL level, ending in `ROLLBACK` |

The web application is the shared artefact; the INFOMAN1 folder will reference
<https://github.com/arcticWulf123/webdev2/tree/week14>.

---

## 9. Change log

| Commit | Change |
| --- | --- |
| `feat: atomic salary-change workflow and employee delete guard` | `SalaryChangeRepository`, three DTOs, `EmployeeService.applySalaryChange`, `PUT` without salary, opening `HIRE` row, delete guard, 409/400 handlers |
| `test: cover the salary ledger and delete guard` | collection grew to 28 requests / 73 assertions; `reset.sql` also removes test departments; README updated |
| `feat: browser CRUD for employees and departments` | employee + department forms, per-field errors from `errors[]`, salary-change form, create/update/delete wiring, highlight of the created row |
| `docs: week14 lecture, checkpoint and evidence` | this file, `lecture.md`, eight evidence images and the rollback transcript, `transaction.sql` |
| `fix: serialize salary changes and guard double submits` | `findByIdForUpdate` row lock in the salary workflow and delete, `withPending` button guard, page clamp after delete, delete confirmation names the employee, four new evidence files and the updated lecture/checkpoint |

Built and verified after each stage with `.\mvnw.cmd clean package`, a live
browser run, Newman and SQL checks.

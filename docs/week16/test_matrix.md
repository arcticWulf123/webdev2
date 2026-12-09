# Week 16 test matrix — F4

Every row below is a test that exists, runs and passes. Nothing is disabled,
filtered or skipped.

## 0. Required minimum vs delivered

| Layer | Required | Delivered | File |
| --- | --- | --- | --- |
| Service / business-rule unit tests | 3 | **8** | `src/test/java/com/midterm/service/EmployeeServiceTest.java` |
| API / security tests | 5 | **12** | `src/test/java/com/midterm/api/EmployeeApiSecurityTest.java` |
| MySQL integration cases | 2 | **2** | `src/test/java/com/midterm/integration/EmployeeTransactionMySqlTest.java` |
| Browser acceptance cases | 8 | **15 checks in 11 scenarios** | `docs/week16/browser/acceptance.js` |
| **Total** | **18** | **37** | `mvn test`: 22 JUnit + 15 browser |

The browser number is deliberately reported twice. Fifteen assertions are not
fifteen independent scenarios; some scenarios need two assertions (a status
message and a row that appears). The scenario count is the honest one.

## 1. Service tests — decisions with mocks

All repositories are Mockito mocks. Expected column describes what the service
must do; the assertion checks the write, the refusal *and* the absence of a
write where relevant.

| # | Rule under test | Expected | Test | Result |
| --- | --- | --- | --- | --- |
| S1 | Create writes the employee and its opening `HIRE` row | one employee, one ledger row, amount = starting salary | `createWritesEmployeeAndOneOpeningHireRow` | Pass |
| S2 | Create with an unknown department | `ResourceNotFoundException`, no writes | `createRefusesMissingDepartment` | Pass |
| S3 | A `HIRE` row posted by hand | `InvalidSalaryChangeException`, ledger untouched | `applySalaryChangeRefusesHireReason` | Pass |
| S4 | Zero salary change | `InvalidSalaryChangeException`, salary unchanged | `applySalaryChangeRefusesZeroAmount` | Pass |
| S5 | Deduction below zero | `SalaryConflictException`, salary unchanged | `applySalaryChangeRefusesDeductionBelowZero` | Pass |
| S6 | Valid raise | salary increases, one ledger row appended | `applySalaryChangeUpdatesSalaryAndAppendsLedger` | Pass |
| S7 | Delete with post-hire history | `EmployeeHasSalaryChangesException`, no delete | `deleteRefusesEmployeeWithPostHireHistory` | Pass |
| S8 | Delete with only the opening `HIRE` row | ledger deleted before employee (FK order) | `deleteRemovesOpeningHireRowBeforeEmployee` | Pass |

What this layer proves: the branch taken and the order of repository calls.
What it does not prove: transactions, SQL constraints, MySQL behaviour.

## 2. API / security tests — real filters, real CSRF

`@SpringBootTest` + `@AutoConfigureMockMvc`, no disabled filters. All requests
pass the real security chain. Storage is H2 (`test` profile); the schema rules
are covered in section 3.

| # | Scenario | Identity | CSRF | Expected | Test |
| --- | --- | --- | --- | --- | --- |
| A1 | Read the employee list anonymously | none | n/a | `401`, `Authentication required` | `anonymousCannotReadEmployees` |
| A2 | Read the employee list | READER | n/a | `200`, 1 row, `E1001` | `readerCanReadEmployeeList` |
| A3 | Create a department | READER | valid | `403` role message, count unchanged | `readerCannotCreateDepartmentWithValidCsrf` |
| A4 | Create a department | MANAGER | valid | `201`, count 1 → 2 | `managerCanCreateDepartmentWithValidCsrf` |
| A5 | Create an employee with `empCode=E1` and a future hire date | MANAGER | valid | `400`, per-field messages for both | `managerGetsValidationErrorsForBadEmployee` |
| A6 | Read a missing employee | READER | n/a | `404`, not `500` | `readerGets404ForMissingEmployee` |
| A7 | Create a department with no token | MANAGER | none | `403`, `Missing or invalid CSRF token`, no row | `managerWithoutCsrfGets403CsrfMessage` |
| A8 | Create a duplicate employee code | MANAGER | valid | `409`, original row kept, count unchanged | `duplicateEmployeeCodeReturns409` |
| A9 | Mutate with no session and no token | none | none | `401`, not a CSRF `403` (D17) | `anonymousMutationGets401NotCsrf403` |
| A10 | List with `sort=notacolumn` | READER | n/a | `400`, `Invalid sort field 'notacolumn'` | `unknownSortFieldReturns400` |
| A11 | List with `page=-1` | READER | n/a | `200`, `number = 0` (clamped; investigated non-defect) | `negativePageIsClampedToFirstPage` |
| A12 | Log in with a correct and a wrong password | none | valid | `200` with role, then `401` | `loginReturns200ForValidCredentialsAnd401ForInvalid` |

Required categories: anonymous denial (A1, A9), role denial (A3), authorized
success (A2, A4, A12), validation failure (A5), missing/conflicting resource
(A6, A8). CSRF is both positive and negative (A3/A4 use a valid token, A7 has
none, A9 has none and no session).

## 3. MySQL integration — the real transaction boundary

Runs on `webdev2_week16_test` as `webdev2_test@localhost`. The class is not
`@Transactional`; assertions read through a second connection. The safety check
runs before every test.

| # | Case | Expected | Test |
| --- | --- | --- | --- |
| M1 | Create commits both rows | employee row + `HIRE` ledger row visible on another connection, drift `0.00` | `createCommitsEmployeeAndHireRow` |
| M2 | Ledger insert fails after the employee insert | trigger reports `employee_rows=1`; after rollback `employee`, ledger and salary lookup all 0 rows | `createRollsBackAfterFirstWrite` |

M2 is the important one: the trigger's `SELECT COUNT(*)` sees the employee row
inside the still-open transaction, so the failure is genuinely *after* the first
write. The trigger message is preserved in
`evidence/rollback-trigger-message.txt`.

## 4. Browser acceptance — real page, real app, real DB

Headless Chrome, `http://127.0.0.1:8082`, seeded database. Every case runs
through the UI; none calls the API directly.

| # | Scenario | Action | Expected | Screenshot |
| --- | --- | --- | --- | --- |
| B1 | Anonymous | open `/` | sign-in panel only, no app view | `01-anonymous.png` |
| B2 | Manager sign-in | sign in as `manager` | app view, role chip `MANAGER` | `02-manager-page-1.png` |
| B3 | First page | count rows | 5 rows, "Showing 5 of 8 employees." | `02-manager-page-1.png` |
| B4 | Pager | read pager | "Page 1 of 2", Previous disabled | `02-manager-page-1.png` |
| B5 | Next page | click Next | 3 rows, Next disabled | `03-pagination.png` |
| B6 | Previous page | click Previous | 5 rows again | `03-pagination.png` |
| B7 | Empty filter | choose Marketing | "No employees match this department.", table hidden | `04-empty-filter.png` |
| B8 | Invalid create | `E1` + hire date 2099 | field errors for `empCode` and `hireDate`, row count unchanged | `05-invalid-create.png` |
| B9 | Valid create | create `W16UI`, salary `4321` | success message with id, row revealed | `06-created-employee.png` |
| B10 | Detail | open the created employee | code `W16UI`, Engineering, `$4,321.00` | `07-detail-view.png` |
| B11 | Delete allowed | edit → delete the created employee | success message, row and detail gone | `08-deleted-employee.png` |
| B12 | Salary change | RAISE `100` on employee 1 | "Salary is now $7,600.00", detail updated | `09-salary-change.png` |
| B13 | Delete guard | delete employee 1 after the raise | `409` salary-history message; row still present after reload | `10-delete-guard.png` |
| B14 | Reader restrictions | sign in as `reader`, open a detail | no manage section, no edit button, no salary form | `11-reader-restricted.png` |
| B15 | Expired session write | clear cookies, submit the create form | sign-in panel with "Your session has expired", not a CSRF error | `12-expired-session.png` |

B15 is the browser regression for defect D17. `results.json` records the 15
assertions and their observed detail strings; `run.log` is the runner output.

## 5. Data used, and why the numbers can be checked by hand

`docs/week16/test_seed.sql`:

| Fact | Value |
| --- | --- |
| departments | 6 (Marketing has no employees) |
| employees | 8 |
| ledger rows | 11 (one `HIRE` per employee, plus 3 post-hire rows) |
| employees with post-hire history | 1, 3, 6 (delete must be refused) |
| employees with only `HIRE` | 2, 4, 5, 7, 8 (delete is allowed) |
| UI pages at 5 rows | 2 (5 + 3) |
| `v_employee_salary` rows / drift | 8 / 0 |

Employee 1 is `7500.00` = `7000.00 HIRE` + `500.00 RAISE`, which is why B12 can
assert exactly `$7,600.00` after a `100` raise.

## 6. Deliberately out of scope

| Not tested | Why | Where it is addressed |
| --- | --- | --- |
| MySQL 5.7 / 8.x compatibility | one server version is installed locally (9.7.2) | version table in `test_report.md` |
| Concurrent salary changes on one row | needs a deliberate race harness; the row lock is Week 14 code | noted as limitation D10 |
| Session timeout after the real 30 minutes | too slow for a suite; cookie clearing exercises the same `401` path | D15 + browser B15 |
| Load / performance | not a Week 16 requirement | — |
| Cross-browser | one engine (Chrome) is available | browser column in `test_report.md` |

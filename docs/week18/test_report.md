# Week 18 test report - final verification of the cumulative application

This report records what was executed against the final application, what the
output was, and what each check can and cannot prove. Every command below was run
on the `finals` branch against the release database
`infoman1_week17_source` and the packaged jar built from the same commit.

- **Repository:** <https://github.com/arcticWulf123/webdev2>
- **Branch:** `finals`, created from `week17` (`05d56fe`)
- **Date of this run:** 2026-12-11
- **Result:** 24 / 24 JUnit tests, 18 / 18 browser checks, database invariants
  and privilege denials all pass. 0 failures, 0 errors, 0 skipped.

---

## 1. Environment

| Item | Value |
| --- | --- |
| Operating system | Windows, PowerShell 5.1 |
| JDK | 26.0.1 (project target: Java 25) |
| Build tool | Maven Wrapper (`mvnw.cmd`) |
| Framework | Spring Boot 4.1.1, application name `finals-hr-catalog` |
| Database | MySQL 9.7.2 at `127.0.0.1:3307` |
| Release database | `infoman1_week17_source` |
| Unit-test database | `webdev2_test` (H2 for most suites) |
| MySQL integration database | `webdev2_week16_test` with trigger `trg_week16_fail_hire` |
| Application port used for UAT | `8083` |

The MySQL-backed suite reads `TEST_DB_URL`, `TEST_DB_USER` and
`TEST_DB_PASSWORD` from the environment. They have no defaults on purpose, so a
missing value fails loudly instead of silently testing the wrong database.

---

## 2. Commands that were run

| # | Command | Purpose | Result |
| --- | --- | --- | --- |
| 1 | `.\mvnw.cmd -B test` | full JUnit suite, H2 plus MySQL | `Tests run: 24, Failures: 0, Errors: 0` |
| 2 | `node docs\week17\browser\acceptance.js` | 6 scripted browser scenarios | 18 / 18 checks pass |
| 3 | `.\docs\week17\release_setup.ps1` | clean release install | 6 / 8 / 11 / 50,900.00 |
| 4 | `.\docs\week17\backup_restore_rehearsal.ps1` | dump, sanitize, restore | see section 6.5 |
| 5 | report, savepoint and privilege scripts | database behaviour | see sections 6.2 - 6.4 |

---

## 3. JUnit results - 24 / 24

```text
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0 -- in com.midterm.api.EmployeeApiSecurityTest
[INFO] Tests run:  1, Failures: 0, Errors: 0, Skipped: 0 -- in com.midterm.exception.GlobalExceptionHandlerTest
[INFO] Tests run:  2, Failures: 0, Errors: 0, Skipped: 0 -- in com.midterm.integration.EmployeeTransactionMySqlTest
[INFO] Tests run:  8, Failures: 0, Errors: 0, Skipped: 0 -- in com.midterm.service.EmployeeServiceTest
[INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Full transcript: [`evidence/mvn-test.txt`](evidence/mvn-test.txt).

| Suite | Tests | What it proves |
| --- | --- | --- |
| `EmployeeServiceTest` | 8 | Service rules with mocked repositories: validation, status and reason rules, duplicate-code handling, delete guard, ledger construction. |
| `EmployeeApiSecurityTest` | 13 | The real security filter chain through `MockMvc`: anonymous `401`, login, role `403`, CSRF rejection, validation `400`, missing `404`, conflict `409`, pagination and filtering. |
| `GlobalExceptionHandlerTest` | 1 | Defect D19: a non-integrity `DataAccessException` becomes a safe `409` with a reference id and no SQL text. |
| `EmployeeTransactionMySqlTest` | 2 | Real MySQL: a failure **after** the employee insert rolls the whole transaction back; the ledger row and cached salary never survive alone. |

The MySQL suite is the important one. Every other test can pass on H2, but H2
does not behave like MySQL when a trigger raises `SIGNAL SQLSTATE '45000'`.
Without this suite the rollback guarantee would only be a claim.

---

## 4. Browser acceptance - 18 / 18 checks, 6 scenarios

Run with `docs/week17/browser/acceptance.js` against the packaged jar and the real
database. Screenshots and the machine-readable result are in
`docs/week17/evidence/browser/`.

| Scenario | Checks | Result |
| --- | --- | --- |
| UAT-1 anonymous protection and real login | anonymous `401`, login page, wrong password | Pass |
| UAT-2 authorized CRUD | create `W17A`, read, update, `+100` raise, delete `W17B` | Pass |
| UAT-3 read-only denial | reader UI hides controls **and** direct call returns `403` | Pass |
| UAT-4 report, filter, pagination | 5 of 8 rows, department filter, empty state | Pass |
| UAT-5 business transaction and forced rollback | trigger failure after the first write, `409`, no partial rows | Pass |
| UAT-6 logout and restart persistence | sign-out clears the session, data survives restart | Pass |

Why both the UI and the API are checked in UAT-3: hiding a button is a
convenience, not a security control. The security control is the server-side
`403`, and the run proves the button is hidden *and* the call is refused.

---

## 5. Negative and security cases

| Case | Request | Expected | Observed |
| --- | --- | --- | --- |
| Anonymous | `GET /api/employees` without a session | `401` | `401` |
| Bad login | wrong password | `401`, no session | rejected, "Invalid username or password." |
| Validation | `POST /api/employees` with `{}` | `400` | `400` with field errors |
| Missing record | `GET /api/employees/999999` | `404` | `404` |
| Duplicate code | create an existing `emp_code` | `409` | `409`, safe message |
| Role | reader calls `POST /api/employees` | `403` | `403` |
| CSRF | `POST /api/employees` with a session cookie but no token | `403` | `403`, "Missing or invalid CSRF token" |
| CSRF | same request with a valid token but empty body | `400` | `400` - validation runs before authorization |

The CSRF pair is the clearest demonstration. The request is identical; only the
token differs, and the status changes from `403` to `400`. That shows the filter
chain rejects the request before the controller is reached, while a token-carrying
request gets as far as body validation.

---

## 6. Database verification

### 6.1 Release counts

```text
departments 6 | employees 8 | ledger_rows 11
employee payroll 50,900.00 | ledger total 50,900.00
v_employee_salary: 8 rows, 50,900.00, drift 0.00
```

Transcript: [`evidence/release-counts.txt`](evidence/release-counts.txt).

`drift` is the view's own consistency check, `employee.salary - SUM(amount_change)`.
Zero across every row is the invariant the whole write workflow exists to protect.

### 6.2 Join view and department report

Run as the report account, which may read only `v_employee_salary`:

| department | employees | payroll |
| --- | --- | --- |
| Engineering | 3 | 21,800.00 |
| Finance | 1 | 5,400.00 |
| HR | 1 | 4,800.00 |
| IT | 1 | 6,500.00 |
| Sales | 2 | 12,400.00 |

Marketing is absent because it has no employees. That is correct inner-join
behaviour: an empty department must not appear as a fake zero row.

Transcript: [`evidence/report-transcript.txt`](evidence/report-transcript.txt).

### 6.3 Savepoint: partial rollback versus full rollback

```text
baseline                    7500.00 | 2 rows | 7500.00 | drift 0.00
both pairs in the txn       8000.00 | 4 rows | 8000.00 | drift 0.00
after ROLLBACK TO SAVEPOINT 7700.00 | 3 rows | 7700.00 | drift 0.00
after full ROLLBACK         7500.00 | 2 rows | 7500.00 | drift 0.00
```

The `7700.00 / 3 rows` line is the proof: the first raise pair survived, the
second pair was undone, and the transaction was still open. Keep in mind that this
is a demonstration of the mechanism - the application itself uses a single
all-or-nothing transaction, not savepoints.

Transcript: [`evidence/savepoint-transcript.txt`](evidence/savepoint-transcript.txt).

### 6.4 Least privilege

| Account | Grant | Denied action | Observed |
| --- | --- | --- | --- |
| `wk17_runtime` | `SELECT, INSERT, DELETE` on `salary_changes` | rewrite a ledger row | `ERROR 1142 UPDATE command denied` |
| `wk17_runtime` | no DDL | create a table | `ERROR 1142 CREATE command denied` |
| `wk17_report` | `SELECT` on `v_employee_salary` only | read `employee` | `ERROR 1142 SELECT command denied` |

Transcript: [`evidence/privilege-denials.txt`](evidence/privilege-denials.txt).

The ledger has no `UPDATE` grant, so a correction has to be a new row. History
cannot be rewritten, even by the application's own account.

### 6.5 Backup and restore

The restore target `infoman1_week17_restore` was built from a sanitized dump and
then checked through its own accounts:

```text
6 departments | 8 employees | 11 ledger rows | payroll 50,900.00
v_employee_salary: 8 rows, 50,900.00, drift 0.00
wk17_restore_runtime cannot UPDATE salary_changes  -> ERROR 1142
wk17_restore_report  cannot SELECT employee        -> ERROR 1142
```

Transcript: [`evidence/restore-verification.txt`](evidence/restore-verification.txt).

A restore is only proven when the reinstalled view and the reinstalled grants
behave like the source, so both are checked, not just the row counts.

---

## 7. Restart and persistence

The application is stopped and started again, then the record created before the
restart is read back. `docs/week17/evidence/restart-persistence.json` records the
result of that check:

```json
{ "empCode": "W17A", "firstName": "ReleaseUpdated", "salary": 4421.00,
  "departmentName": "Engineering" }
```

If the data lived in a Java collection, that file could not exist after a restart.
The Week 18 video repeats the same stop/start step live.

---

## 8. Defects and incidents found during verification

| # | Finding | Cause | Fix |
| --- | --- | --- | --- |
| D19 | A MySQL `SIGNAL` produced `500` instead of a safe error | `SIGNAL` arrives as `DataAccessException`, not `DataIntegrityViolationException` | handler widened to `DataAccessException`, returns `409` with a reference and no SQL text |
| T1 | Two MySQL tests errored with `'url' must start with "jdbc"` | `TEST_DB_URL` was not set in that shell | environment variables loaded before the run; no code change |
| I1 | The report view showed `drift 7,000.00` | a ledger row was zeroed by an administrative `UPDATE` during a rehearsal | seed value restored; the drift column reported the break correctly, which is what it is for |

I1 is worth keeping in the report. It was not a code bug, but it showed that the
consistency column does its job: the damage was visible in one query instead of
being discovered months later.

---

## 9. Limitations of this report

- Single user, single machine. No load, concurrency or soak testing.
- Browser checks run in one Chrome session; no cross-browser matrix.
- H2 is used for most suites. Only the two transaction tests use MySQL, so H2
  and MySQL differences are covered narrowly, not exhaustively.
- The restore rehearsal's built-in assertion expects the post-UAT source
  (`6 / 9 / 13 / 55,321.00`). Run against a clean source it restores
  `6 / 8 / 11 / 50,900.00` and stops at that assertion, so the clean result is
  verified with the queries in section 6.5 instead.
- No performance numbers are claimed. The composite ledger index exists for the
  history query, but its effect was not measured.
- Sessions are `http-only`, `SameSite=Lax`, 30-minute timeout, but the demo runs
  over plain HTTP with `SESSION_COOKIE_SECURE=false`; production would require
  HTTPS.

---

## 10. Evidence index

| File | Contents |
| --- | --- |
| `evidence/mvn-test.txt` | JUnit summary and build result |
| `evidence/release-counts.txt` | release counts, payroll, ledger total, view and drift |
| `evidence/report-transcript.txt` | report-account queries for the view and department rollup |
| `evidence/savepoint-transcript.txt` | partial rollback versus full rollback |
| `evidence/privilege-denials.txt` | grants plus the `ERROR 1142` denials |
| `evidence/restore-verification.txt` | restored copy, its view and its grants |
| `docs/week17/evidence/browser/` | 12 screenshots, `results.json`, `run.log` |
| `docs/week17/evidence/restart-persistence.json` | record read back after a restart |

All transcripts are plain text copied from the terminal, so they can be diffed
and re-checked without opening a screenshot.

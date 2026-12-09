# Week 16 test report — F4

**Run date:** 2026-12-09
**Branch:** `week16` (from `week15` at `ab67e72`)
**Result:** 22 JUnit tests + 15 browser checks, all passing, 0 failures,
0 errors, 0 skipped.

---

## 1. Environment

| Component | Version |
| --- | --- |
| JDK | 26.0.1 (`pom.xml` targets 25) |
| Spring Boot | 4.1.1 |
| Spring Security | 7.1.1 |
| Spring Framework | 7.0.9 |
| Hibernate ORM | 7.4.5.Final |
| MySQL Server | 9.7.2 at `127.0.0.1:3307` |
| MySQL Connector/J | 9.7.0 |
| Maven Wrapper | 3.9.9 |
| Node.js | 24.18.0 |
| playwright-core | 1.65.2 (installed outside the repo) |
| Chrome | installed at `C:\Program Files\Google\Chrome\Application\chrome.exe`, headless |
| OS | Windows |

---

## 2. Result summary

| Layer | Command | Tests | Time | Result |
| --- | --- | --- | --- | --- |
| Service | `mvnw -Dtest=EmployeeServiceTest test` | 8 | 0.75 s | Pass |
| API/security | `mvnw -Dtest=EmployeeApiSecurityTest test` | 12 | 18.50 s | Pass |
| MySQL integration | `mvnw -Dtest=EmployeeTransactionMySqlTest test` | 2 | 2.89 s | Pass |
| All JUnit | `mvnw test` | **22** | ~22 s | **BUILD SUCCESS** |
| Browser | `node docs/week16/browser/acceptance.js` | **15 checks / 11 scenarios** | ~25 s | Pass |
| **Total** | | **37 checks** | | |

Raw summary: `evidence/mvn-test-summary.txt`.

The 18.5 s in the API class is application-context startup, not slow tests; the
12 methods take milliseconds once the context is up.

---

## 3. MySQL setup and the safety boundary

The suite never touches the development database. `test_db_setup.ps1` refuses to
run unless the target is exactly `webdev2_week16_test`, and
`EmployeeTransactionMySqlTest` asserts both the schema name and the account
before its first write.

```powershell
# Local secrets live in %TEMP%\opencode\week16-secrets.ps1 and are not committed.
. "$env:TEMP\opencode\week16-secrets.ps1"

# Destructive by design: rebuilds the database, accounts, grants, seed, trigger.
.\docs\week16\test_db_setup.ps1
```

Output (`evidence/test-db-setup.log`): 6 departments, 8 employees, 11 ledger
rows, 8 view rows, drift 0, trigger `trg_week16_fail_hire` present, and three
expected privilege denials.

`auth_user` rows are intentionally *not* in the seed: passwords are BCrypt
hashes produced at run time, never committed. After a reset, provision them:

```powershell
$env:DB_URL      = $env:TEST_DB_URL
$env:DB_USER     = 'root'
$env:DB_PASSWORD = $env:MYSQL_ROOT_PASSWORD
$env:PROVISION_READER_PASSWORD  = 'reader-pass'
$env:PROVISION_MANAGER_PASSWORD = 'manager-pass'

java -jar target\taskmanager-0.0.1-SNAPSHOT.jar --spring.profiles.active=provision
```

Then start the app against the test database:

```powershell
$env:DB_URL      = $env:TEST_DB_URL
$env:DB_USER     = $env:TEST_DB_USER
$env:DB_PASSWORD = $env:TEST_DB_PASSWORD
$env:SESSION_COOKIE_SECURE = 'false'

java -jar target\taskmanager-0.0.1-SNAPSHOT.jar `
  --server.port=8082 --spring.jpa.hibernate.ddl-auto=validate
```

`ddl-auto=validate` is passed for the evidence run to prove the runtime account
can see the schema but cannot change it.

---

## 4. What the tests actually observed

### 4.1 JUnit

| Class | Tests | Observed |
| --- | --- | --- |
| `EmployeeServiceTest` | 8 | each business rule takes the expected branch; refusals write nothing |
| `EmployeeApiSecurityTest` | 12 | `401` anonymous, `403` role, `403` CSRF for a signed-in user, `401` for a signed-out write, `400` validation, `404` missing, `409` duplicate, `200/201` success |
| `EmployeeTransactionMySqlTest` | 2 | commit leaves both rows on a second connection; rollback leaves none and reports `employee_rows=1` |

### 4.2 Browser

`evidence/browser/results.json` lists all 15 assertions with the text the page
actually showed. Highlights:

- `Showing 5 of 8 employees.` / `Page 1 of 2` → `Page 2 of 2` with 3 rows;
- `No employees match this department.` for Marketing;
- `empCode must be 3 to 5 characters` and `hireDate cannot be in the future`
  from the server, not only from HTML validation;
- `Employee W16UI created with ID 9.` then the row appears on page 2;
- `RAISE applied. Salary is now $7,600.00.` and the detail reflects it;
- `409` delete refusal for an employee with history, row survives a reload;
- `Your session has expired. Please sign in again.` after clearing cookies and
  submitting a write.

### 4.3 Database after the runs

`evidence/mysql-final-state.txt`:

| Check | Value |
| --- | --- |
| departments / employees | 6 / 8 |
| ledger rows | 12 (seed 11 + the browser's RAISE) |
| drift rows (`salary ≠ SUM(ledger)`) | 0 |
| leftover rows from test codes (`MYSQL1`, `FAIL1`, `W16UI`) | 0 |

The browser run is not idempotent by design: it creates, changes and deletes
rows. Re-running the browser suite requires re-running `test_db_setup.ps1`,
otherwise the salary assertion starts from `7600.00` instead of `7500.00`.

---

## 5. Defects found and fixed during this work

| # | Defect | Fixed | Regression test |
| --- | --- | --- | --- |
| D16 | `spring.jpa.show-sql=true` in the shipped profile logged every statement | moved to `application-dev.properties` | live check: 0 lines default, 8 lines dev |
| D17 | CSRF ran before auth, so an expired session got `403` instead of `401` | `JsonAccessDeniedHandler` returns `401` for anonymous CSRF failures | `anonymousMutationGets401NotCsrf403` + browser B15 |

Details, before/after evidence and the investigated non-defects are in
`defects.md`.

---

## 6. Evidence index

| File | Content |
| --- | --- |
| `evidence/mvn-test-summary.txt` | `Tests run` lines and `BUILD SUCCESS` |
| `evidence/test-db-setup.log` | full setup output: seed counts, trigger, privilege denials |
| `evidence/mysql-final-state.txt` | post-run counts and drift, read as the two restricted accounts |
| `evidence/rollback-trigger-message.txt` | surefire line containing `employee_rows=1` |
| `evidence/live-checks.log` | live `401` for an anonymous write; 0 vs 8 SQL log lines |
| `evidence/d16-before.txt` | the shipped logging config at `HEAD` before the fix |
| `evidence/d17-before-handler.java` | the handler at `HEAD` before the fix |
| `evidence/browser/01`–`12-*.png` | one screenshot per browser scenario |
| `evidence/browser/results.json` | the 15 assertions, pass flag and observed detail |
| `evidence/browser/run.log` | runner console output |

---

## 7. Reproduce from zero

```powershell
# 1. Build
.\mvnw.cmd -B -DskipTests package

# 2. Test database + secrets (local only)
. "$env:TEMP\opencode\week16-secrets.ps1"
.\docs\week16\test_db_setup.ps1

# 3. JUnit layers (the mysql-test profile is activated by the test class)
.\mvnw.cmd -B test

# 4. Provision the two login accounts, then start the app on 8082
#    (commands in section 3)

# 5. Browser acceptance (passwords come from the environment, never the file)
$env:NODE_PATH  = "$env:TEMP\opencode\w15-browser\node_modules"
$env:READER_PW  = '<local test password>'
$env:MANAGER_PW = '<local test password>'
node docs\week16\browser\acceptance.js
```

The browser runner writes screenshots and `results.json` to
`docs/week16/evidence/browser/`.

---

## 8. Limits of this run

- One OS, one JDK, one MySQL version, one browser engine. The suite does not
  claim portability it has not tested.
- API/security tests use H2, because they test HTTP and security state, not SQL.
  Constraints, the view and rollback are proved on MySQL in the integration
  layer.
- The real 30-minute session timeout was not waited out; clearing the cookie
  reaches the same `401` path and runs in milliseconds. This is the same
  documented limitation as Week 15 (D15).
- The tests run on one machine against one local database. There is no CI
  pipeline in this course, so "it passes" means this machine, this commit.

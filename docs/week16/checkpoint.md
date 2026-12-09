# Week 16 checkpoint — F4: a tested, feature-complete app

- **Repository:** <https://github.com/arcticWulf123/webdev2>
- **Branch:** `week16`, created from `week15` (`ab67e72`)
- **Application root:** repository root; frontend in
  `src/main/resources/static/`
- **Runtime database:** unchanged — MySQL 9.7.2, schema `infoman1_week8`, app
  account `hr_app@localhost`
- **Test database:** new, disposable — `webdev2_week16_test`, accounts
  `webdev2_test@localhost` (app) and `webdev2_report@localhost` (report view)
- **New in this branch:** 22 JUnit tests, a 15-check browser suite, a disposable
  MySQL fixture with a forced post-write rollback, two defect fixes, and the
  Week 16 documentation set
- **Result:** `BUILD SUCCESS`; 22 JUnit tests and 15 browser checks pass, 0
  skipped

Week 16 is cumulative. The Week 13 read interface, the Week 14 write workflow and
the Week 15 login/roles/CSRF behaviour all still work, and the new tests exercise
them rather than replacing them.

---

## 1. Requirements → feature → test

| # | Requirement | What was built | Test | Result |
| --- | --- | --- | --- | --- |
| R1 | At least 3 service/business-rule unit tests | `EmployeeServiceTest`, 8 tests, repositories mocked | `mvnw -Dtest=EmployeeServiceTest test` | Pass — 8/8 |
| R2 | At least 5 API/security tests | `EmployeeApiSecurityTest`, 12 tests, real filter chain | `mvnw -Dtest=EmployeeApiSecurityTest test` | Pass — 12/12 |
| R3 | Cover anonymous denial, role denial, authorized success, validation failure, missing/conflicting resource | Cases A1–A12 in `test_matrix.md` | same class | Pass — all five categories, plus CSRF positive and negative |
| R4 | At least 2 MySQL integration cases | `EmployeeTransactionMySqlTest`: multi-row commit, forced post-write rollback | `mvnw -Dtest=EmployeeTransactionMySqlTest test` | Pass — 2/2 |
| R5 | Rollback proved *after* the first write | `trg_week16_fail_hire` counts the employee row inside the open transaction and reports `employee_rows=1` | M2 + surefire line | Pass — verified on a second connection |
| R6 | At least 8 browser acceptance cases | `browser/acceptance.js`, 15 checks in 11 scenarios | `node docs/week16/browser/acceptance.js` | Pass — 15/15 |
| R7 | No skipped or filtered tests | no `@Disabled`, no `exclude`, no `-Dtest` mask in the reported run | full `mvn test` | Pass — 22 run, 0 skipped |
| R8 | Disposable test DB, no live data | `test_db_setup.ps1` + `test_seed.sql`; fictional 6/8/11 seed | setup log + `mysql-final-state.txt` | Pass — name guard, smoke checks, drift 0 |
| R9 | Secrets only from env or ignored files | `week16-secrets.ps1` in `%TEMP%`; `application-mysql-test.properties` has no defaults | `git grep` for passwords | Pass — no secret in the branch |
| R10 | Real schema, real constraints, restricted accounts | `docs/week13/schema.sql`, `view.sql`, `docs/week15/schema_security.sql` applied by the setup script | setup log; privilege denials | Pass — runtime view/DDL denied, report base-table read denied |
| R11 | Preserve Week 13–15 behaviour | no endpoint, DTO or UI removed; only logging config and the 403/401 split changed | browser B1–B15, API A1–A12 | Pass |
| R12 | Defects found, fixed and documented | D16 SQL logging, D17 CSRF-on-expiry; D18 noted | `defects.md` | Pass — before/after evidence |
| R13 | Required docs and evidence | `lecture.md`, `test_matrix.md`, `test_report.md`, `defects.md`, `checkpoint.md`, `evidence/` | this folder | Pass |

---

## 2. What changed

### 2.1 Test code (new)

| File | Purpose |
| --- | --- |
| `src/test/java/com/midterm/service/EmployeeServiceTest.java` | business rules with Mockito; write order, refusals, two-row create |
| `src/test/java/com/midterm/api/EmployeeApiSecurityTest.java` | real filters, CSRF, roles, validation, 404/409, login |
| `src/test/java/com/midterm/integration/EmployeeTransactionMySqlTest.java` | real MySQL commit and rollback, second-connection assertions |
| `src/test/resources/application-test.properties` | H2, `create-drop`, safe for the API layer |
| `src/test/resources/application-mysql-test.properties` | real MySQL, `validate`, credentials only from `TEST_DB_*` |

### 2.2 Test fixtures and tooling (new)

| File | Purpose |
| --- | --- |
| `docs/week16/test_db_setup.ps1` | builds the disposable DB, accounts, grants, seed, trigger, smoke checks |
| `docs/week16/test_seed.sql` | hand-checkable fictional data with named invariants |
| `docs/week16/rollback_trigger.sql` | fails the ledger insert after the employee insert and proves it |
| `docs/week16/browser/acceptance.js` | 11-scenario headless Chrome suite with screenshots |

### 2.3 Production code (changed)

| File | Change | Why |
| --- | --- | --- |
| `src/main/resources/application.properties` | `show-sql=false`; formatting removed | D16 |
| `src/main/resources/application-dev.properties` | new; SQL logging for local debugging | D16 |
| `src/main/java/com/midterm/security/JsonAccessDeniedHandler.java` | anonymous CSRF failure → `401`; signed-in → `403` | D17 |
| `pom.xml` | `spring-boot-starter-test`, `spring-security-test`, `spring-boot-webmvc-test` | test support; Spring Boot 4 moved MockMvc autoconfiguration into its own module |

No API path, request/response field, database table or frontend behaviour was
changed. D17 changes one status code for one previously ambiguous case; D16
changes log output only.

---

## 3. Setup and run

Full sequence in `test_report.md` section 7. Short version:

```powershell
. "$env:TEMP\opencode\week16-secrets.ps1"   # local only, never committed
.\docs\week16\test_db_setup.ps1             # destructive: rebuild test DB
.\mvnw.cmd -B test                          # 22 JUnit tests

# provision reader/manager, start the app on 8082, then:
$env:NODE_PATH  = "$env:TEMP\opencode\w15-browser\node_modules"
$env:READER_PW  = '<local test password>'
$env:MANAGER_PW = '<local test password>'
node docs\week16\browser\acceptance.js      # 15 browser checks
```

The normal app run is unchanged: `java -jar target\taskmanager-0.0.1-SNAPSHOT.jar`
with `DB_URL` / `DB_USER` / `DB_PASSWORD` pointing at `infoman1_week8` as
`hr_app`. The test database is never referenced by `application.properties`.

---

## 4. Versions actually used

| Component | Version |
| --- | --- |
| JDK | 26.0.1 (`pom.xml` targets 25) |
| Spring Boot | 4.1.1 |
| Spring Security | 7.1.1 |
| Spring Framework | 7.0.9 |
| Hibernate ORM | 7.4.5.Final |
| MySQL Server | 9.7.2 |
| MySQL Connector/J | 9.7.0 |
| Maven Wrapper | 3.9.9 |
| Node.js / playwright-core | 24.18.0 / 1.65.2 |
| Browser | Chrome, headless, 1360×950 |

---

## 5. Test log — actual vs expected

| Area | Expected | Actual | Status |
| --- | --- | --- | --- |
| Service tests | 3+ | 8/8 | Pass |
| API/security tests | 5+ | 12/12 | Pass |
| MySQL integration | 2 | 2/2 | Pass |
| Browser acceptance | 8+ | 15 checks / 11 scenarios | Pass |
| Skipped tests | 0 | 0 | Pass |
| Commit case (M1) | both rows committed, drift 0 | row + `HIRE` visible on another connection, drift `0.00` | Pass |
| Rollback case (M2) | failure after the employee insert, nothing left | trigger `employee_rows=1`; 0 employee, 0 ledger, 0 salary matches | Pass |
| Seeded data | 6 departments, 8 employees, 11 ledger rows | same; view drift 0 | Pass |
| Privilege smoke checks | 3 denials | runtime view `denied`, runtime DDL `denied`, report base table `denied` | Pass |
| D16 live check | no SQL statements in the shipped profile | 0 lines default, 8 lines with `dev` | Pass |
| D17 live check | anonymous write is `401` | `401 Authentication required`; manager without token still `403` | Pass |
| Browser: pagination | 5 + 3 rows, two pages | `Page 1 of 2` → `Page 2 of 2`, counts match | Pass |
| Browser: validation | server messages, no new row | `empCode must be 3 to 5 characters`, `hireDate cannot be in the future` | Pass |
| Browser: delete guard | `409`, row survives | message shown, row present after reload | Pass |
| Browser: expiry | sign-in form, not a CSRF error | `Your session has expired. Please sign in again.` | Pass |

Raw output: `evidence/mvn-test-summary.txt`,
`evidence/browser/run.log`, `evidence/mysql-final-state.txt`.

---

## 6. Evidence

All files are in `docs/week16/evidence/`.

| File | Content |
| --- | --- |
| `mvn-test-summary.txt` | per-class `Tests run` lines and `BUILD SUCCESS` |
| `test-db-setup.log` | full setup transcript: counts, trigger, three denials |
| `mysql-final-state.txt` | post-run counts/drift read as both restricted accounts |
| `rollback-trigger-message.txt` | surefire line with `employee_rows=1` |
| `live-checks.log` | D16 (0 vs 8 lines) and D17 (`401`) observed live |
| `d16-before.txt` | shipped logging config at `HEAD` before D16 |
| `d17-before-handler.java` | denial handler at `HEAD` before D17 |
| `browser/01`–`12-*.png` | one screenshot per browser scenario |
| `browser/results.json` | all 15 assertions with observed text |
| `browser/run.log` | browser runner console output |

The browser was driven by `playwright-core` installed under
`%TEMP%\opencode\w15-browser` (outside the repository); only its output is
committed. No screenshot or log contains a password, session id or CSRF token.

---

## 7. Known defects and limitations

Week 16 closes two defects and adds one limitation; the Week 15 list still
applies.

| # | Item | Impact | Plan |
| --- | --- | --- | --- |
| D16 | SQL logging in the shipped profile | fixed: logging moved to `dev` | — |
| D17 | Expired session reported as CSRF `403` | fixed: anonymous CSRF failure is `401` | — |
| D18 | Signed-in user with a rotated CSRF token must reload | one failed save after a multi-tab login | add refresh-and-retry in `api.js` if needed |
| D15 | 30-minute timeout not waited out in tests | session loss simulated by clearing cookies; same `401` path | documented; behaviour confirmed |
| D1, D4–D7, D10–D14 | see `docs/week15/checkpoint.md` | unchanged | unchanged |

Non-defects confirmed by measurement are listed in `defects.md` section 3:
negative page, non-positive size and unknown sort are already handled correctly.

---

## 8. INFOMAN1 link (dual-enrolled)

This branch is the application-layer half of Week 16. The database half —
`EXPLAIN` interpretation, index trade-off, migration ownership, a joined/view
report with hand-checked totals, a successful transaction, a rolled-back
transaction, runtime/report privilege denials, and a cross-layer defect
diagnosis (D16's `?page`/`?sort` investigation plus a real database-side
failure) — is in the INFOMAN1 repository:

- INFOMAN1 `week16/`:
  <https://github.com/arcticWulf123/infoman1/tree/main/week16> —
  `lecture.md`, `test_matrix.md`, `verification.sql`, `defects.md`,
  `checkpoint.md`, `evidence/`
- Shared artefacts: `docs/week13/schema.sql`, `docs/week13/view.sql`,
  `docs/week16/test_seed.sql`
- WEBDEV2 branch URL recorded in the INFOMAN1 checkpoint:
  <https://github.com/arcticWulf123/webdev2/tree/week16>

The disposable test database and its two restricted accounts are created by
`docs/week16/test_db_setup.ps1`, so the INFOMAN1 checks run against the same
schema and grants the application uses.

---

## 9. Change log

| Commit | Change |
| --- | --- |
| `test: service, API security and MySQL transaction suites` | three test classes, H2 and MySQL test profiles, test dependencies |
| `fix: keep SQL logging out of the shipped profile` | D16: default `show-sql=false`, new `dev` profile |
| `fix: report an expired session as 401 on a write` | D17: anonymous CSRF failure → `401`, signed-in stays `403` |
| `test: browser acceptance suite and Week 16 evidence` | 11-scenario Chrome suite, screenshots, DB setup log, live checks |
| `docs: week16 lecture, matrix, report, defects and checkpoint` | this document set |

Built and verified with `.\mvnw.cmd -B test` (22/22), the browser suite (15/15),
a live run of the shipped profile (0 SQL log lines) and `dev` (8), and SQL
checks read as both restricted test accounts.

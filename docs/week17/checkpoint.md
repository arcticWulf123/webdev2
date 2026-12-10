# Week 17 checkpoint - F5: release, documentation and handoff

- **Repository:** <https://github.com/arcticWulf123/webdev2>
- **Branch:** `week17`, created from `week16` (`dc0fea5`)
- **Application root:** repository root; release files in `docs/week17/release/`
- **Release database:** `infoman1_week17_source` (disposable)
- **Restore target:** `infoman1_week17_restore` (disposable)
- **Schema revision:** `wk17-1`, identical to the INFOMAN1 `week17/release/` bundle
- **Result:** `BUILD SUCCESS`; **24 JUnit tests**, **18 browser UAT checks**,
  restore rehearsal and restart-persistence check all pass, 0 skipped

Week 17 is cumulative. The Week 13 read interface, Week 14 write workflow,
Week 15 login/roles/CSRF behaviour and Week 16 test suites still run. The only
production behaviour changes are the new `/health` endpoint and a clearer `409`
for a database refusal.

---

## 1. Requirements -> feature -> test

| # | Requirement | What was built | Test / evidence | Result |
| --- | --- | --- | --- | --- |
| R1 | Reproducible clean install | `release/schema.sql`, migration, `seed.sql`, `views.sql`, `execution_order.md` | `release_setup.ps1`; 6 / 8 / 11, payroll 50,900.00, drift 0.00 | Pass |
| R2 | Sanitized restricted access control | `access_control.sql` placeholders, no password committed | `SHOW GRANTS`; `evidence/backup/restored_grants_and_view.txt` | Pass |
| R3 | Same object names as INFOMAN1 | identical release bundle in both repositories | diff / checksum check in the INFOMAN1 checkpoint | Pass |
| R4 | Deployment and smoke test | packaged jar, `/health`, documented env vars | `GET /health` -> `UP/UP`; `setup.md` | Pass |
| R5 | Backup/restore rehearsal | `backup_restore_rehearsal.ps1`, sanitized dump, new empty target | counts, rows, view, constraints, grants, app workflow | Pass |
| R6 | No destructive reset of the real DB | scripts refuse any name except the two Week 17 disposable names | script guards + `infoman1_week8` untouched | Pass |
| R7 | UAT, at least 6 scenarios | `browser/acceptance.js` | 18 checks / 6 scenarios, 0 failed | Pass |
| R8 | Executed UAT record | `uat.md` with tester, date, expected/actual, limitations | this folder | Pass |
| R9 | Updated API documentation | `api.md`, including `/health`, errors and the `409` change | review against controllers/DTOs | Pass |
| R10 | User documentation | `user_guide.md` | task-based walkthrough | Pass |
| R11 | Lecture and checkpoint | `lecture.md`, `checkpoint.md` | this folder | Pass |
| R12 | Evidence | screenshots, `results.json`, run logs, DB transcripts | `evidence/` | Pass |

---

## 2. What changed

### 2.1 Production code

| File | Change | Why |
| --- | --- | --- |
| `src/main/java/com/midterm/controller/HealthController.java` | new public `GET /health` | release smoke check without Actuator |
| `src/main/java/com/midterm/dto/HealthResponse.java` | new `status`/`database` record | expose only two safe words |
| `src/main/java/com/midterm/security/SecurityConfig.java` | permits `/health` | the endpoint must work before login |
| `src/main/java/com/midterm/exception/GlobalExceptionHandler.java` | handles `DataAccessException` as a safe `409` with a reference | fixes D19: a MySQL `SIGNAL` became `500` |

No endpoint, DTO field, table, view or frontend behaviour was removed. The
frontend still calls `window.API_BASE = ""` and remains same-origin.

### 2.2 Test code

| File | Purpose |
| --- | --- |
| `src/test/java/com/midterm/exception/GlobalExceptionHandlerTest.java` | a non-integrity database refusal is a `409` with a reference and no SQL text |
| `src/test/java/com/midterm/api/EmployeeApiSecurityTest.java` | added the public health check case |

### 2.3 Release and tooling

| File | Purpose |
| --- | --- |
| `docs/week17/release/schema.sql` | clean-install tables and constraints |
| `docs/week17/release/seed.sql` | self-contained fictional 6 / 8 / 11 seed |
| `docs/week17/release/views.sql` | `v_employee_salary` from versioned code |
| `docs/week17/release/migrations/001_...` | additive composite history index |
| `docs/week17/release/access_control.sql` | sanitized runtime/report template |
| `docs/week17/release/access_control_maintenance.sql` | sanitized backup/restore template |
| `docs/week17/release/execution_order.md` | install, backup and restore order |
| `docs/week17/release_setup.ps1` | name-guarded clean install |
| `docs/week17/provision_users.ps1` | BCrypt user provisioning |
| `docs/week17/backup_restore_rehearsal.ps1` | dump, sanitize, restore, verify |
| `docs/week17/uat_rollback_trigger.sql` | deterministic failed insert after the employee write |
| `docs/week17/browser/acceptance.js` | 18-check Chrome UAT |
| `docs/week17/setup.md`, `api.md`, `user_guide.md`, `uat.md`, `lecture.md` | documentation set |

---

## 3. Setup and run

```powershell
# Local secrets only; never committed.
. "$env:TEMP\opencode\week17-secrets.ps1"
. "$env:TEMP\opencode\week16-secrets.ps1"

cd C:\Users\User\webdev2
.\mvnw.cmd -B test                      # 24 JUnit tests
.\mvnw.cmd -B -DskipTests package

.\docs\week17\release_setup.ps1         # disposable source DB
.\docs\week17\provision_users.ps1

# start the app on 8083 as wk17_runtime, then:
node docs\week17\browser\acceptance.js  # 18 browser checks

.\docs\week17\backup_restore_rehearsal.ps1
```

Full prerequisites and the exact environment variables are in `setup.md`
section 1-2. The browser runner needs `NODE_PATH` and the two test passwords:

```powershell
$env:NODE_PATH  = "$env:TEMP\opencode\w15-browser\node_modules"
$env:READER_PW  = $env:WK17_READER_PASSWORD
$env:MANAGER_PW = $env:WK17_MANAGER_PASSWORD
node docs\week17\browser\acceptance.js
```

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
| MySQL client / dump | 9.7.2 |
| Maven Wrapper | 3.9.9 |
| Node.js / playwright-core | 24.18.0 / 1.65.2 |
| Browser | Chrome, headless, 1360 x 950 |
| Shell | Windows PowerShell 5.1 |

---

## 5. Test log - actual vs expected

| Area | Expected | Actual | Status |
| --- | --- | --- | --- |
| JUnit | all pass, 0 skipped | 24 / 24 | Pass |
| Browser UAT | 6 scenarios | 18 checks / 6 scenarios | Pass |
| Clean install | 6 / 8 / 11, 50,900.00 | same, drift 0.00 | Pass |
| Anonymous API | `401` | `401` | Pass |
| Wrong password | rejected | "Invalid username or password." | Pass |
| Authorized CRUD | create/read/update/salary/delete | all reflected in UI and DB | Pass |
| Read-only direct write | `403` | `403` | Pass |
| Pagination | 5 + 3 rows | 5 + 3, Next disabled on page 2 | Pass |
| Empty filter | empty state | "No employees match..." | Pass |
| Forced rollback | no partial rows, safe error | `409`, no `W17C`, counts unchanged | Pass |
| Logout | next read `401` | `401` | Pass |
| Restart | `W17A` survives | id 9, 4,421.00 | Pass |
| Restore counts | 6 / 9 / 13 / 55,321.00 | same | Pass |
| Restore view | 9 rows, drift 0.00 | same | Pass |
| Restored constraints | duplicate / status / FK refused | 1062 / 3819 / 1452 | Pass |
| Restored grants | runtime DML only, report view only | five `SHOW GRANTS` blocks | Pass |
| App on restored DB | workflow succeeds | `+50 RAISE`, create/delete round trip | Pass |

Raw output: `evidence/mvn-test-summary.txt`, `evidence/release-setup.log`,
`evidence/browser/run.log`, `evidence/browser/results.json`,
`evidence/db-after-uat.txt`, `evidence/restart-persistence.json`,
`evidence/backup/`.

---

## 6. Evidence index

| File | Content |
| --- | --- |
| `evidence/mvn-test-summary.txt` | per-class test counts and `BUILD SUCCESS` |
| `evidence/release-setup.log` | clean install transcript with grants and counts |
| `evidence/browser/01-...png` - `12-...png` | one screenshot per UAT step |
| `evidence/browser/results.json` | all 18 assertions with observed text |
| `evidence/browser/run.log` | browser runner console output |
| `evidence/db-after-uat.txt` | counts, W17A row, ledger total, drift, no rollback rows |
| `evidence/restart-persistence.json` | W17A after restart |
| `evidence/backup/dump_inspection.txt` | four tables, zero DEFINER/USE/DROP/CREATE DATABASE |
| `evidence/backup/source_dump_sanitized.sql` | the restored dump |
| `evidence/backup/restore_summary.txt` | target counts and rows |
| `evidence/backup/restored_grants_and_view.txt` | five accounts and the view definer |
| `evidence/backup/restore_app_workflow.txt` | app workflow against the target |
| `evidence/backup/restored_after_app.txt` | target state after the workflow |

The browser and database passwords are read from environment variables.
Screenshots and logs contain no password, session id or CSRF token.

---

## 7. Defects and limitations

| # | Item | Impact | Plan |
| --- | --- | --- | --- |
| D19 | MySQL `SIGNAL` surfaced as `500` | fixed: safe `409` with reference; rollback unchanged | done |
| D22 | Target install reused source account names and revoked source grants | fixed: each database has its own account pair | done |
| D18 | Rotated CSRF token needs one reload | one failed save after a multi-tab login | unchanged from Week 16 |
| D15 | 30-minute timeout not waited out | session loss simulated by signing out/clearing cookies | documented |
| - | Local HTTP only | `SESSION_COOKIE_SECURE=false` in rehearsal | set `true` behind HTTPS |
| - | No remote host | local packaged release is the accepted path | unchanged |

Earlier defects D1-D17 are listed in `docs/week15/checkpoint.md` and
`docs/week16/checkpoint.md`. No earlier API path or frontend behaviour was
removed.

---

## 8. INFOMAN1 link (dual-enrolled)

The database half of Week 17 is in the INFOMAN1 repository:

- `week17/lecture.md` - release, backup/restore and UAT theory;
- `week17/setup.md` - clean install and restore commands;
- `week17/restore_report.md` - observed dump/restore rehearsal;
- `week17/uat.md` - 5 executed database scenarios;
- `week17/checkpoint.md` - requirement map and evidence index;
- `week17/release/` - the identical `wk17-1` bundle;
- `week17/evidence/` - dump inspection, restore transcripts, SQL UAT.

Repository URL:
<https://github.com/arcticWulf123/infoman1/tree/main/week17>

Both repositories use the same object names, column names and schema revision,
so the application in this branch runs against either the source or the
restored database.

---

## 9. Change log

| Commit | Change |
| --- | --- |
| `<code commit>` | health endpoint, database-refusal `409`, tests, release bundle and rehearsal scripts |
| `<docs commit>` | setup, API, user guide, UAT, lecture and evidence |
| `<checkpoint commit>` | this checkpoint and reciprocal links |

The final branch head is recorded in the commit that adds this checkpoint.
No force-push was used. Earlier week branches are preserved.

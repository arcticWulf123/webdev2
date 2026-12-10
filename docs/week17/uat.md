# Week 17 UAT - executed release acceptance

**Result: 18 / 18 browser checks passed, 0 failed.**
Every scenario below was executed against the packaged application and the
disposable release database. No scenario is hypothetical.

| Item | Value |
| --- | --- |
| Date (browser UAT) | 2026-12-09, 20:35 +08:00 |
| Date (restart check) | 2026-12-09, 20:37 +08:00 |
| Tester | Course author, local rehearsal workstation |
| Application | `target/taskmanager-0.0.1-SNAPSHOT.jar`, branch `week17` |
| App URL | `http://127.0.0.1:8083` |
| Database | `infoman1_week17_source` (disposable) |
| DB account | `wk17_runtime@localhost` |
| Browser | Chrome, headless, 1360 x 950 |
| Seed | 6 departments / 8 employees / 11 ledger rows |
| Runner | `docs/week17/browser/acceptance.js` |
| Raw output | `evidence/browser/run.log` |
| Assertions | `evidence/browser/results.json` |

---

## 1. Scenario matrix

### UAT-1 - anonymous protection and real login

| Step | Expected | Actual | Status |
| --- | --- | --- | --- |
| Anonymous `GET /api/employees` | `401` | `401` | Pass |
| Anonymous `GET /health` | `200` UP/UP | `200` `{"status":"UP","database":"UP"}` | Pass |
| Open `/` anonymously | sign-in panel only | login visible, app view hidden | Pass |
| Sign in with a wrong password | rejected, no app view | "Invalid username or password." | Pass |
| Sign in as manager | app view + role | `manager / MANAGER`, 5 of 8 rows | Pass |

Evidence: `evidence/browser/01-anonymous.png`,
`02-bad-login.png`, `03-manager-page-1.png`.

### UAT-2 - authorized CRUD

| Step | Expected | Actual | Status |
| --- | --- | --- | --- |
| Create `W17A` (Engineering, 4321.00) | `201`, row appears | `Employee W17A created with ID 9.` | Pass |
| Read the detail | committed values | `W17A / Engineering / $4,321.00` | Pass |
| Update name and job title | detail refreshes | `ReleaseUpdated Candidate / Verifier II` | Pass |
| Apply `+100 RAISE` | salary `4,421.00`, one ledger row | `Salary is now $4,421.00.` | Pass |
| Create `W17B`, then delete it | `204`, row and HIRE row removed | "Employee ... deleted." | Pass |

Evidence: `06-created-detail.png`, `07-updated-with-raise.png`,
`08-deleted-temp-employee.png`.

Database cross-check after the scenario:

```
employees 9 | ledger_rows 13 | payroll 55321.00 | view_rows 9 | drift 0.00
W17A: ReleaseUpdated Candidate, Verifier II, 4421.00, two ledger rows summing 4421.00
W17B: 0 rows (delete removed the employee and its opening HIRE row)
```

### UAT-3 - read-only denial

| Step | Expected | Actual | Status |
| --- | --- | --- | --- |
| Sign in as reader | list visible | yes | Pass |
| Detail view | no management controls | manage section, edit and salary form hidden | Pass |
| Direct `POST /api/employees` as reader (with CSRF) | `403` | `403 You do not have permission...` | Pass |

Evidence: `11-reader-denied.png`.

The direct call matters: hiding the buttons is only presentation. The server
still enforces the role.

### UAT-4 - report, filter and pagination

| Step | Expected | Actual | Status |
| --- | --- | --- | --- |
| Page 1 | 5 of 8 rows | "Showing 5 of 8 employees." | Pass |
| Next | 3 rows, Next disabled | 3 rows, `Page 2 of 2` | Pass |
| Previous | back to 5 rows | 5 rows | Pass |
| Department = Engineering | 3 rows | "Showing 3 of 3 employees." | Pass |
| Department = Marketing | empty state | "No employees match this department." and `Page 0 of 0` | Pass |

Evidence: `04-filter-engineering.png`, `05-filter-empty.png`.

The report view was also checked separately as the report account:
9 rows, payroll `55,321.00`, ledger `55,321.00`, drift `0.00`
(`infoman1/week17/evidence/uat-report-transcript.txt`).

### UAT-5 - business transaction and forced rollback

The UAT trigger `trg_week17_uat_fail_hire` rejects the ledger insert for the
marker amount `999999.99`, **after** the employee insert has already run inside
the open transaction.

| Step | Expected | Actual | Status |
| --- | --- | --- | --- |
| Manager posts `W17C` with salary `999999.99` | write refused | `409` | Pass |
| Response body | safe message + reference | "The database rejected this change; nothing was saved. Reference ..." | Pass |
| List after reload | no `W17C` row, no partial ledger row | 5 of 9 rows, no `W17C` | Pass |
| Database | 9 employees / 13 ledger rows | same as before the attempt | Pass |

Evidence: `09-rollback-api-response.png`, `10-after-rollback.png`,
`evidence/db-after-uat.txt`.

This is the Week 16 D19 fix in action. Before Week 17 the same failure produced
an opaque `500`; now the transaction still rolls back **and** the client gets a
safe `409` with a support reference.

### UAT-6 - logout and restart persistence

| Step | Expected | Actual | Status |
| --- | --- | --- | --- |
| Sign out | sign-in view | login view | Pass |
| `GET /api/employees` after logout | `401` | `401` | Pass |
| Stop and restart the application | process healthy | `health=200 UP/UP` | Pass |
| Sign in after restart | `W17A` still there | id 9, `ReleaseUpdated Candidate`, `4,421.00` | Pass |

Evidence: `12-after-logout.png`, `evidence/restart-persistence.json`.

The restart check proves the data is in MySQL, not in an in-memory cache.

---

## 2. Expected vs actual summary

| Item | Expected | Actual |
| --- | --- | --- |
| Browser checks | 6 scenarios, 1+ each | 18 checks, 6 scenarios |
| Failed checks | 0 | 0 |
| Seeded rows before UAT | 6 / 8 / 11 | 6 / 8 / 11 |
| Rows after UAT | 9 employees, 13 ledger rows | 9 / 13 |
| Payroll after UAT | `55,321.00` | `55,321.00` |
| View drift | `0.00` | `0.00` |
| Rollback leftovers | none | none |
| Restart persistence | `W17A` survives | yes |

---

## 3. Restore-target UAT

The same packaged jar was pointed at `infoman1_week17_restore` as
`wk17_restore_runtime`:

| Step | Observed |
| --- | --- |
| Health | `UP/UP` |
| Restored rows | 9 employees, 13 ledger rows, payroll `55,321.00` |
| Weighted W17A row | id 9, `Verifier II`, `4,421.00` |
| Salary change | `+50 RAISE` -> `4,471.00` |
| Create/delete round trip | `R17C` created and deleted, total back to 9 |
| Final state | 9 employees, 14 ledger rows, payroll `55,371.00`, drift `0.00` |

Evidence: `infoman1/week17/evidence/restore_app_workflow.txt`,
`restored_after_app.txt`, `restore_constraint_checks.txt`.

---

## 4. Fixes made during UAT

| Finding | Fix | Re-test |
| --- | --- | --- |
| D19: a MySQL `SIGNAL` became `500` | `GlobalExceptionHandler` handles `DataAccessException` | Rollback now `409`, `nothing was saved`, reference id |
| Release bundle seed depended on Week 8 rows | self-contained fictional seed | clean install 6 / 8 / 11 |
| Target install revoked source account grants | target uses `wk17_restore_runtime` / `wk17_restore_report` | both installations keep their own grants |
| MySQL 9 dump tried to read masking policies | `--skip-masking-policies` | dump completes |
| Dump emitted `LOCK TABLES` | `--skip-add-locks` | restore account needs no extra grant |

---

## 5. Limitations

- The UAT ran on local HTTP, so `SESSION_COOKIE_SECURE=false`. A real HTTPS
  deployment must set it to `true`.
- The 30-minute session timeout was not waited out; session loss was simulated
  by signing out and by clearing cookies in Week 16. The `401` path is the same.
- D18 remains: a signed-in user whose CSRF token was rotated in another tab may
  need one reload before the next save.
- The restore rehearsal is a local disposable database, not a remote host. The
  packaging and commands are the same; only the host would change.
- The report view is not exposed over HTTP; it is checked as the report account.

---

## 6. Sign-off

All six required scenarios executed and passed. The release is acceptable for
the course handoff with the limitations above recorded.

| Role | Name | Date |
| --- | --- | --- |
| Tester | Course author | 2026-12-09 |
| Reviewer | Self-check against the Week 17 checklist | 2026-12-10 |

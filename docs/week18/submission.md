# Week 18 submission - cumulative application and database release

This folder is the Week 18 deliverable. It does not introduce new features; it
documents the finished system, records the evidence, and indexes the walkthrough
video that demonstrates it.

| Item | Value |
| --- | --- |
| Repository | <https://github.com/arcticWulf123/webdev2> |
| Submission branch | `finals` (created from `week17`, `05d56fe`) |
| Database release | <https://github.com/arcticWulf123/infoman1> branch `main`, folder `week18/` |
| Video | <https://youtu.be/RViBOFYopMA> - "WEBDEVINFOMAN FINAL DEMO", unlisted, 17:36 |
| Database | MySQL 9.7.2, schema `infoman1_week17_source`, revision `wk17-1` |
| Application | Spring Boot 4.1.1, `finals-hr-catalog`, packaged jar on port 8083 |
| Test result | 24 / 24 JUnit, 18 / 18 browser checks, 0 failures |
| Release counts | 6 departments, 8 employees, 11 ledger rows, payroll 50,900.00, drift 0.00 |

The video is one recording with two labelled parts: the application first, then
the database. The database half is also indexed in
`infoman1/week18/submission.md`.

---

## 1. What is in this folder

| File | Purpose |
| --- | --- |
| `submission.md` | this file: links, video index, requirement map, verification steps |
| `lecture.md` | the cumulative walkthrough: architecture, security, transactions, testing, tradeoffs |
| `test_report.md` | what was executed, the actual output, and what each result proves |
| `readiness.md` | separate handover assessment: inventory, setup, risks, known gaps |
| `evidence/` | plain-text transcripts from the final verification run |

Supporting documents from the Week 17 release are still the reference for the
details:

| Document | Covers |
| --- | --- |
| [`../week17/setup.md`](../week17/setup.md) | prerequisites, environment variables, build, install, run |
| [`../week17/api.md`](../week17/api.md) | endpoints, payloads, status codes, CSRF contract |
| [`../week17/user_guide.md`](../week17/user_guide.md) | task-based guide for the person using the app |
| [`../week17/uat.md`](../week17/uat.md) | the six executed acceptance scenarios |
| [`../week17/checkpoint.md`](../week17/checkpoint.md) | Week 17 requirement-to-evidence table |
| [`../week17/lecture.md`](../week17/lecture.md) | why the release is built the way it is |
| [`../week17/release/execution_order.md`](../week17/release/execution_order.md) | install, backup and restore order |

---

## 2. Video chapter index

Recorded on the `week17` commit (`05d56fe`). The `finals` branch contains the same
application code and adds only this documentation folder, so every demonstration
in the video applies unchanged.

| Time | Part | Chapter |
| --- | --- | --- |
| 00:00 | A | Identity, requirements, repository and topology |
| 01:30 | A | Architecture trace: one request through all three layers |
| 03:30 | A | Sign in and authenticated CRUD for employees and departments |
| 06:00 | A | Negative and security cases: `400`, `404`, `409`, `401`, `403`, CSRF |
| 08:00 | A | Atomic salary workflow and a forced failure after the first write |
| 09:30 | A | Tests, release check and restart persistence |
| 10:30 | A | Contribution, design tradeoff, root cause and limitations |
| 11:00 | B | Database model, keys, constraints and the salary invariant |
| 12:30 | B | Join view and department report, drift 0.00 |
| 13:30 | B | Savepoint: partial rollback versus full rollback |
| 14:45 | B | Least privilege: grants and `ERROR 1142` denials |
| 16:00 | B | Backup, sanitized dump and restore into an empty target |
| 17:00 | B | Handoff checklist and limitations |

Total length 17:36. The marks are approximate chapter starts for a 17:36 cut, so a
chapter may begin a few seconds before or after its mark. Playback was checked
signed out in a private window; the video is unlisted, not private.

---

## 3. Requirement coverage

### 3.1 Application and delivery

| # | Requirement | Where it is proven | Result |
| --- | --- | --- | --- |
| W1 | Cumulative application, all earlier weeks still working | `test_report.md` sections 3-4; browser run | Pass |
| W2 | `finals` branch created from `week17` | branch history, this file | Pass |
| W3 | Four Week 18 documents plus evidence | this folder | Pass |
| W4 | References to setup, API and user guides | section 1 table | Pass |
| W5 | Unlisted video, plays signed out | link above, private-window check | Pass |
| W6 | Timestamped chapters | section 2 | Pass |
| W7 | Identity and topology segment | chapter 1 | Pass |
| W8 | Architecture trace | chapter 2, `lecture.md` section 2 | Pass |
| W9 | Authenticated CRUD for two resources | chapter 3, `test_report.md` section 4 | Pass |
| W10 | Negative and security cases | chapter 4, `test_report.md` section 5 | Pass |
| W11 | Atomic workflow plus forced post-write rollback | chapter 5, `test_report.md` section 6.3 | Pass |
| W12 | Tests, release and restart | chapter 6, `test_report.md` sections 3 and 7 | Pass |
| W13 | Individual defense | chapter 7, `readiness.md` section 6 | Pass |

### 3.2 Architecture and security rules

| # | Rule | Where it is shown |
| --- | --- | --- |
| S1 | Frontend is vanJS, served by Spring Boot, same origin | `static/js/config.js` (`API_BASE = ""`), `lecture.md` section 1 |
| S2 | Spring Boot is the only application layer; MySQL is the store | `pom.xml`, `application.properties`, `lecture.md` section 2 |
| S3 | Restricted database identity, not root | `evidence/privilege-denials.txt`, `lecture.md` section 6 |
| S4 | Passwords stored as BCrypt hashes | `auth_user`, `security/UserProvisioner.java` |
| S5 | Roles enforced on the backend | `EmployeeController` `@PreAuthorize`, `test_report.md` section 5 |
| S6 | CSRF enforced with a session token | `SecurityConfig.java:52-57`, `test_report.md` section 5 |
| S7 | No secrets in the repository, video or history | placeholders in `release/`, environment variables, `evidence/` |
| S8 | Fictional data only | `release/seed.sql` |

---

## 4. How to verify this submission in ten minutes

1. **Install the release database.** From the repository root:

```powershell
. "$env:TEMP\opencode\week17-secrets.ps1"
. "$env:TEMP\opencode\week16-secrets.ps1"
.\docs\week17\release_setup.ps1
```

Expected: `6 / 8 / 11 / 50,900.00`, view 8 rows, drift 0.00.

2. **Run the tests.**

```powershell
.\mvnw.cmd -B test
```

Expected: `Tests run: 24, Failures: 0, Errors: 0` and `BUILD SUCCESS`.

3. **Start the application.**

```powershell
$env:DB_URL      = "jdbc:mysql://127.0.0.1:3307/infoman1_week17_source?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER     = "wk17_runtime"
$env:DB_PASSWORD = $env:WK17_RUNTIME_PASSWORD
$env:SESSION_COOKIE_SECURE = "false"
java -jar target\taskmanager-0.0.1-SNAPSHOT.jar --server.port=8083
```

4. **Open <http://127.0.0.1:8083>**, sign in as the manager account, and check that
   the list shows 5 of 8 rows.

5. **Confirm the database view** as the report account:

```powershell
Get-Content -Raw C:\Users\User\infoman1\week17\report_checks.sql |
  & "C:\Program Files\MySQL\MySQL Server 9.7\bin\mysql.exe" -h 127.0.0.1 -P 3307 `
    -u wk17_report --table infoman1_week17_source
```

Expected: 8 rows, 50,900.00, drift 0.00, and Marketing missing from the rollup.

Everything else in this folder is explanation and evidence for those five steps.

---

## 5. What changed in Week 18

Documentation and hygiene only. No endpoint, table, view, DTO field or frontend
behaviour changed after `05d56fe`.

| Path | Change |
| --- | --- |
| `docs/week18/submission.md` | new |
| `docs/week18/lecture.md` | new |
| `docs/week18/test_report.md` | new |
| `docs/week18/readiness.md` | new |
| `docs/week18/evidence/*.txt` | new transcripts from the final verification run |
| `.gitignore` | ignores local rehearsal scripts and recording notes |

Because the application code is unchanged, the Week 17 evidence still applies:
`docs/week17/evidence/` holds the browser screenshots, the machine-readable check
results, the release setup log and the restart-persistence record.

---

## 6. Known limitations

State these before a reviewer finds them:

- **Single user, local machine.** No load, concurrency or soak testing was run.
- **No per-user ownership.** Any manager may edit any employee.
- **No `@Version` column.** Concurrent edits are serialised by a pessimistic row
  lock, not by optimistic version checking.
- **No retry policy** for lock timeouts or deadlock victims.
- **The report view is not exposed over HTTP.** It is verified as the database
  report account, which is the correct boundary but means the browser cannot show
  the rollup.
- **Plain HTTP locally.** The session cookie is `http-only` and `SameSite=Lax`, but
  `SESSION_COOKIE_SECURE=false` is required for `127.0.0.1`; production needs HTTPS.
- **Testing is broad but not exhaustive.** H2 covers most suites; MySQL covers the
  two transaction tests.
- **The restore rehearsal asserts post-UAT counts.** Run against a clean source it
  restores `6 / 8 / 11 / 50,900.00` and stops at its built-in assertion; that clean
  result is verified with the queries in `test_report.md` section 6.5.

Each of these is a deliberate boundary with a stated mitigation, not an unknown.

# Week 18 readiness assessment - can someone else take this over?

`test_report.md` answers "does it work?". This file answers a different question:

> If I disappear, can another developer install this, run it, change it, and know
> when they have broken it?

The short answer is **yes, with four caveats** listed in section 5. Everything else
in this document supports that verdict or explains the caveats.

---

## 1. Verdict by area

| Area | Rating | Basis |
| --- | --- | --- |
| Install from scratch | Ready | `release_setup.ps1` rebuilds the database and asserts 6 / 8 / 11 / 50,900.00 |
| Run the application | Ready | documented environment variables, packaged jar, `GET /health` |
| Automated tests | Ready | 24 JUnit tests, one MySQL-backed suite, `BUILD SUCCESS` |
| Acceptance evidence | Ready | 18 browser checks, screenshots, JSON results, UAT record |
| Security posture | Ready with caveats | least privilege and CSRF enforced; no HTTPS locally, no per-user ownership |
| Concurrency | Adequate for coursework | pessimistic row lock, no retry policy, no `@Version` |
| Documentation | Ready | setup, API, user guide, UAT, two lectures, test report, this file |
| Operability | Basic | single instance, logs to stdout, no metrics, no automated backup schedule |

Ratings are about handover risk, not marks. "Basic" means it works but would need
work before real production use.

---

## 2. Repository inventory

```text
src/main/java/com/midterm/
  controller/    EmployeeController, DepartmentController, AuthController, HealthController
  service/       EmployeeService, DepartmentService
  repository/    EmployeeRepository, SalaryChangeRepository, DepartmentRepository, AppUserRepository
  model/         Employee, SalaryChange, Department, AppUser, enums
  dto/           request and response records (no entity leaks)
  security/      SecurityConfig, JsonAuthEntryPoint, JsonAccessDeniedHandler, AppUserDetailsService
  exception/     GlobalExceptionHandler and typed domain exceptions
src/main/resources/
  application.properties      environment-driven config, ddl-auto=none
  static/                     index.html, css, js (vanJS, same origin)
src/test/java/com/midterm/    24 tests across four suites
docs/week17/                  release SQL, scripts, setup, API, user guide, UAT, evidence
docs/week18/                  this handover set
```

Two things to notice as a new maintainer:

- There is no `entity/` folder; the domain classes are in `model/`. Search there
  before assuming something is missing.
- `docs/week17/release/` is not a backup. It is the installable schema, seed, view
  and grant template. Treat it as source code.

---

## 3. First run on a new machine

Prerequisites: JDK 25 or newer, MySQL 8 or newer, PowerShell, and the repository
cloned. Then:

```powershell
# 1. secrets, never committed
. "$env:TEMP\opencode\week17-secrets.ps1"
. "$env:TEMP\opencode\week16-secrets.ps1"

# 2. build
.\mvnw.cmd -B package

# 3. database
.\docs\week17\release_setup.ps1

# 4. tests
.\mvnw.cmd -B test

# 5. run
$env:DB_URL      = "jdbc:mysql://127.0.0.1:3307/infoman1_week17_source?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER     = "wk17_runtime"
$env:DB_PASSWORD = $env:WK17_RUNTIME_PASSWORD
$env:SESSION_COOKIE_SECURE = "false"
java -jar target\taskmanager-0.0.1-SNAPSHOT.jar --server.port=8083
```

Then `http://127.0.0.1:8083` should show the sign-in page, and
`http://127.0.0.1:8083/health` should return `{"status":"UP","database":"UP"}`.

If step 3 fails with an "unexpected database name" guard, that is the script
protecting you: it only drops `infoman1_week17_source` and
`infoman1_week17_restore`, never `infoman1_week8`.

---

## 4. Common maintenance tasks and where to change them

| Task | Files to touch | How you know it worked |
| --- | --- | --- |
| Add a column | `release/migrations/NNN_*.sql`, entity, DTO, mapper, `api.md` | migration is idempotent; existing rows keep values |
| Change a validation rule | DTO annotation, service rule, matching test | unit test fails first if the rule is wrong |
| Add an endpoint | controller method, `@PreAuthorize`, DTO, service method, API test | `401` anonymous, `403` reader, `2xx` manager |
| Change salary behaviour | `EmployeeService`, `EmployeeRepository` lock query, MySQL transaction test | ledger total still equals cached salary |
| Change access rules | `SecurityConfig`, `@PreAuthorize`, security tests | the 13 API/security tests cover the matrix |
| Adjust the report | `release/views.sql` (installable) and the report script | drift stays 0.00; report account can still read only the view |

The rule that keeps this safe: **schema comes from versioned SQL, never from
Hibernate**. `spring.jpa.hibernate.ddl-auto=none` is deliberate. If you add a field
and forget the migration, the application fails loudly at query time instead of
silently creating a column that production does not have.

---

## 5. Risks and known gaps

| # | Risk | Severity | Current mitigation | Recommended next step |
| --- | --- | --- | --- | --- |
| R1 | Concurrent salary edits rely on a pessimistic lock only | Medium | `SELECT ... FOR UPDATE` before the update; single-transaction write | add `@Version` and a retry for lock timeouts |
| R2 | No per-user ownership; any manager edits any employee | Medium | role check at the controller | add an owner/team column and a service-level check |
| R3 | Local HTTP, `SESSION_COOKIE_SECURE=false` | Medium | only for `127.0.0.1`; cookie is `http-only`, `SameSite=Lax` | terminate TLS and set `true` outside local runs |
| R4 | Backup is a rehearsal, not a schedule | Medium | documented, tested restore into an empty target | add a scheduled dump and a retention policy |
| R5 | Report view is not reachable over HTTP | Low | verified through the report account | expose a read-only reporting endpoint if the UI needs it |
| R6 | No metrics or alerting | Low | `/health` for a smoke check | add Actuator or a small metrics endpoint |
| R7 | Tests mostly on H2 | Low | two MySQL tests cover transactions | run the API suite against MySQL in CI |
| R8 | Restore script asserts post-UAT counts | Low | documented; clean result verified separately | parametrize the expected counts |
| R9 | Seed and demo data are the same database | Low | `release_setup.ps1` rebuilds in seconds | use separate schemas for demo and test |

Nothing in that table blocks a handover for coursework. R1 to R4 are the four
caveats from section 1.

---

## 6. Individual defense notes

Four statements, each with the evidence a reviewer can check:

1. **Contribution.** I built the schema and its constraints, the Spring Boot API and
   service layer, the vanJS frontend, the 24-test suite, the release scripts and the
   documentation. Evidence: every file in `src/` and `docs/`, plus the test
   transcripts.
2. **Design tradeoff.** Caching `employee.salary` keeps list reads cheap and keeps
   history in the ledger, at the cost of an atomic two-table write. Evidence:
   `EmployeeService`, `EmployeeTransactionMySqlTest`, `drift 0.00` in the view.
3. **Root cause I would highlight.** A MySQL `SIGNAL` is a `DataAccessException`,
   not a `DataIntegrityViolationException`, so a forced failure surfaced as `500`.
   The handler was widened to return `409` with a reference and no SQL text.
   Evidence: defect D19 in `test_report.md`, `GlobalExceptionHandlerTest`.
4. **Limitation I would state first.** No optimistic locking and no per-user
   ownership; correctness under concurrency rests on a row lock. Evidence: risks R1
   and R2 above.

If asked "what would you do with one more week?", the answer is R1 and R2: add a
version column plus retry, and an ownership rule with service-level enforcement.

---

## 7. Sign-off

| Question | Answer |
| --- | --- |
| Does it install from the repository alone? | Yes, with documented environment variables |
| Does it run without the author present? | Yes |
| Can a failure be diagnosed from the docs and logs? | Yes for the documented cases; new failures need the stack trace |
| Is the security model enforced server-side? | Yes - roles, CSRF and least-privilege accounts |
| Is the data recoverable? | Yes - sanitized dump restored into an empty target, verified |
| Are the limitations stated? | Yes - section 5 and `submission.md` section 6 |

Ready for submission. Not ready for production without R1 to R4 addressed.

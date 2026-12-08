# Week 15 checkpoint — F3: Authentication and Authorization

- **Repository:** <https://github.com/arcticWulf123/webdev2>
- **Branch:** `week15`, created from `week14` (`b7ce950`)
- **Application root:** repository root; frontend in
  `src/main/resources/static/`
- **Persistence:** MySQL 9.7.2, schema `infoman1_week8`; the app connects as the
  restricted account `hr_app@localhost`, never `root`
- **Domain:** unchanged from week 14 — `department` → `employee` →
  `salary_changes`
- **New in this branch:** login/session, BCrypt passwords, `READER` / `MANAGER`
  roles enforced on the server, CSRF protection, `auth_user` table

Week 15 is cumulative: the Week 13 read interface and the Week 14 write workflow
still work. This branch adds a login in front of both.

---

## 1. Requirements → feature → test

| # | Requirement | Feature / file | Test | Result |
| --- | --- | --- | --- | --- |
| R1 | A real login replaces the open API | `SecurityConfig` filter chain; `AuthController` `/api/auth/login`; `AppUserDetailsService`; `auth_user` table | `POST /api/auth/login` as `reader` / `manager` | Pass — `200`, session cookie, session id rotates |
| R2 | Passwords are stored safely | `BCryptPasswordEncoder`; `auth_user.password_hash`; `UserProvisioner` | Inspect column with SQL | Pass — `$2a$`, 60 chars, never echoed by the API |
| R3 | Test users are provisioned without committing secrets | `provision` profile reads `PROVISION_READER_PASSWORD` / `PROVISION_MANAGER_PASSWORD`; `docs/week15/schema_security.sql` | Run the provisioner twice | Pass — hashes created/updated, no plaintext stored, no secret in git |
| R4 | Two roles with different capabilities | `READER` (reads) and `MANAGER` (reads + mutations); `@PreAuthorize("hasRole('MANAGER')")` on every mutation | Cases 4–6 of the security matrix | Pass — READER `403`, MANAGER `201/200/204/409` |
| R5 | The UI reflects the role | `js/app.js` toggles `[data-manager-only]`; login view + user chip in `index.html` | Headless Chrome run; `ui-02` / `ui-03` screenshots | Pass — READER has no create/edit section, MANAGER does |
| R6 | Hiding a button is not the security boundary | Direct `curl` with a READER session and a valid CSRF token | `POST`, `PUT`, `DELETE` as READER | Pass — all `403`, row counts unchanged |
| R7 | Session-based auth, safe cookie | `HttpSession`, `HttpOnly`, `SameSite=Lax`, `Secure` parameterised, 30-minute timeout, logout invalidates | Login `Set-Cookie`; logout then reuse the cookie | Pass — logout `204`, later reads `401` |
| R8 | CSRF is enabled and required | `HttpSessionCsrfTokenRepository`, plain `CsrfTokenRequestAttributeHandler`, `GET /api/auth/csrf`; JS sends the header | MANAGER write with no token and with a wrong token | Pass — `403 Missing or invalid CSRF token`; DB unchanged |
| R9 | 401, role-403 and CSRF-403 are distinguishable | `JsonAuthEntryPoint`, `JsonAccessDeniedHandler`, `GlobalExceptionHandler` | Cases 1, 3, 5, 7 | Pass — different status/message for each |
| R10 | A denial changes no data | SQL counts before/after each denial | Cases 5 and 7 | Pass — `7/15/20` before and after |
| R11 | Week 14 CRUD still works | Same MANAGER session runs create/update/delete/salary/guarded delete | Case 6 | Pass — `201/200/204/409` as designed |
| R12 | The app runs with least-privilege DB access | `hr_app` has `SELECT` on `auth_user` only; `ddl-auto=validate` | Boot log + `SHOW GRANTS` | Pass — starts and validates as `hr_app`, DDL denied |
| R13 | No secret is committed | Redacted transcript; `application.properties.example`; `.gitignore` | `git grep` for passwords/hashes | Pass — only placeholders and `<redacted>` |
| R14 | Decisions and trade-offs are documented | `docs/week15/lecture.md` | Read | Pass — matrix, authn/authz, session vs token, passwords, CSRF/CORS, annotated config |

---

## 2. Setup and run

Prerequisites and the Week 13 bootstrap are unchanged
(`docs/week13/checkpoint.md` section 2). Week 15 adds two steps: create the auth
table, then provision the test users.

### 2.1 Create the auth table and grant

As the maintainer (`root`), after `schema.sql` / `seed.sql` / `view.sql`:

```powershell
$mysql = "C:\Program Files\MySQL\MySQL Server 9.7\bin\mysql.exe"
Get-Content -Raw docs\week15\schema_security.sql |
  & $mysql -h 127.0.0.1 -P 3307 -u root -D infoman1_week8
```

This creates `auth_user` and grants **`SELECT` only** to `hr_app@localhost`. The
application can read a user at login; it cannot create, edit or delete users.
Verify:

```sql
SHOW GRANTS FOR 'hr_app'@'localhost';
-- ... GRANT SELECT ON `infoman1_week8`.`auth_user` TO `hr_app`@`localhost`
```

> The table is `auth_user`, not `app_user`, because Week 8 already left an
> unrelated `app_user` in `infoman1_week8`. Reusing that name would either fail
> or depend on leftover columns, so older work is left untouched.

### 2.2 Provision fictional test users

Passwords are supplied at run time through environment variables and are never
written to a file or the repository. Choose local test values:

```powershell
$env:DB_URL      = "jdbc:mysql://127.0.0.1:3307/infoman1_week8?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER     = "root"                  # maintainer: the only account that may write auth_user
$env:DB_PASSWORD = "<maintainer password>"
$env:PROVISION_READER_PASSWORD  = "<local test password>"
$env:PROVISION_MANAGER_PASSWORD = "<local test password>"

.\mvnw.cmd package -DskipTests
java -jar target\taskmanager-0.0.1-SNAPSHOT.jar --spring.profiles.active=provision
```

The `provision` profile creates/updates `reader` (READER) and `manager`
(MANAGER), stores only the BCrypt hash, logs the hash **prefix** (`$2a$`) and
shuts down. It is idempotent: re-running updates the two rows instead of
duplicating them.

### 2.3 Normal run (restricted account, schema validation)

```powershell
$env:DB_USER     = "hr_app"
$env:DB_PASSWORD = "<runtime password>"

java -jar target\taskmanager-0.0.1-SNAPSHOT.jar `
  --server.port=8081 --spring.jpa.hibernate.ddl-auto=validate
# http://localhost:8081/
```

`ddl-auto` stays `none` in `application.properties`; `validate` is passed for the
evidence run to prove the runtime account can see the schema but cannot change
it. Open the page, sign in as `reader` or `manager`.

### 2.4 Behind HTTPS

Set `SESSION_COOKIE_SECURE=true`. `Secure`, `HttpOnly` and `SameSite=Lax` are
already configured; only the HTTPS flag changes per environment.

---

## 3. Versions actually used

| Component | Version |
| --- | --- |
| JDK | 26.0.1 (`pom.xml` targets 25) |
| Spring Boot | 4.1.1 |
| Spring Security | 7.1.1 (`config`, `core`, `crypto`, `web`) |
| Spring Framework | 7.0.9 |
| Hibernate ORM | 7.4.5.Final |
| MySQL Server | 9.7.2 |
| MySQL Connector/J | 9.7.0 |
| Maven Wrapper | 3.9.9 |
| Browser used for evidence | Chrome, headless, 1280×900 |

---

## 4. API contract after week 15

Every endpoint except the four public ones now requires a session. Mutations also
require the role **and** a CSRF token.

### Public

| Method | Path | Body | Success | Notes |
| --- | --- | --- | --- | --- |
| `GET` | `/api/auth/csrf` | — | `200` `{headerName,token}` | starts a session; token is raw (not XOR-masked) |
| `POST` | `/api/auth/login` | `username`, `password` | `200` `{username,role}` | session id rotates; old CSRF token is replaced |

### Authenticated (any role)

| Method | Path | Body | Success | Notes |
| --- | --- | --- | --- | --- |
| `GET` | `/api/auth/me` | — | `200` `{username,role}` | never returns the hash |
| `POST` | `/api/auth/logout` | — | `204` | handled by Spring's logout filter; session invalidated, cookie deleted |
| `GET` | `/api/employees`, `/api/employees/{id}` | — | `200` | unchanged from week 14 |
| `GET` | `/api/employees/{id}/salary-changes` | — | `200` | unchanged |
| `GET` | `/api/departments` | — | `200` | unchanged |

### MANAGER only (mutations, all also require CSRF)

| Method | Path | Success |
| --- | --- | --- |
| `POST` / `PUT` / `DELETE` | `/api/departments`, `/api/departments/{id}` | `201` / `200` / `204` |
| `POST` / `PUT` / `DELETE` | `/api/employees`, `/api/employees/{id}` | `201` / `200` / `204` |
| `POST` | `/api/employees/{id}/salary-changes` | `201` |

### Error contract

| Status | When | Message |
| --- | --- | --- |
| `401` | no session, or wrong password at login | `Authentication required` / `Invalid username or password` |
| `403` | valid session, role too low | `You do not have permission to perform this action` |
| `403` | valid session, CSRF token missing/wrong | `Missing or invalid CSRF token` |
| `400` / `404` / `409` | validation, unknown id, business rule | unchanged from week 14 |

A failed login returns `401` **and** creates no authenticated session. A CSRF
header is required on `POST` / `PUT` / `DELETE`; `GET` is unaffected.

---

## 5. Test log — actual vs expected

Full transcript: `docs/week15/evidence/security-matrix.txt`. UI run: section 6.

| Test | Expected | Actual | Status |
| --- | --- | --- | --- |
| Anonymous `GET /api/employees` | `401` | `401 Authentication required` | Pass |
| Login `reader` / `manager` with correct password | `200`, session cookie | `200`, `Set-Cookie` `HttpOnly; SameSite=Lax`, id rotated | Pass |
| Login with wrong password | `401` | `401 Invalid username or password`; `/me` still `401` | Pass |
| READER list / detail / departments / history | `200` ×4 | all `200` with real rows | Pass |
| READER `POST/PUT/DELETE/salary` with valid CSRF | `403` ×4 | all `403 You do not have permission…` | Pass |
| Rows after READER denials | unchanged | `7/15/20` → `7/15/20` | Pass |
| MANAGER department create/rename/delete | `201/200/204` | `201`, `200`, `204` | Pass |
| MANAGER employee create/update/delete | `201/200/204` | `201`, `200`, `204` | Pass |
| MANAGER salary change | `201`, salary updated | `201`, `41500.00` | Pass |
| MANAGER delete of an employee with history | `409` | `409` (Week 14 guard intact) | Pass |
| MANAGER write, no CSRF / wrong CSRF | `403` ×2 | `403 Missing or invalid CSRF token`, rows unchanged | Pass |
| Logout then reuse the cookie | `204`, then `401` | `204`; `GET /api/employees` `401`; `/me` `401` | Pass |
| Response bodies leak password/hash | none | `0` occurrences | Pass |
| `auth_user` contains plaintext | none | only `$2a$` 60-char hashes | Pass |
| App runs as `hr_app` with `ddl-auto=validate` | starts | started, schema validated | Pass |
| Final row counts | baseline | `7/15/20`; `v_employee_salary` drift `0.00` | Pass |

---

## 6. Evidence

All files are in `docs/week15/evidence/`.

| File | Content |
| --- | --- |
| `security-matrix.txt` | the eight scenarios end to end: identity, CSRF context, status, body, before/after row counts, secret checks |
| `ui-01-login.png` | signed out: only the sign-in card, no records |
| `ui-02-reader.png` | READER signed in: records visible, no create/edit section, role chip |
| `ui-03-manager.png` | MANAGER signed in: mutation controls visible, role chip |

### How the evidence was produced

The HTTP transcript is written by a PowerShell script that uses `curl.exe` with a
real cookie jar and a real CSRF token for every write. It never prints a password,
session id or token; those fields are replaced with `<redacted>` before the file
is saved. Screenshots come from headless Chrome driven by `playwright-core`
against `http://127.0.0.1:8081/`. Both scripts live outside the repository
(`%TEMP%\opencode\`); only their output is committed.

---

## 7. Known defects and limitations

Numbering continues from the week 14 list.

| # | Item | Impact | Plan |
| --- | --- | --- | --- |
| D1 | Newman collection requires an empty employee table | Fixed codes/ids collide with seed rows | Documented; `reset.sql` first. Seed-independent tests are a week 16 task |
| D4 | Pager has no jump/page-size control | Cosmetic | Not planned |
| D5 | Salaries display as USD | Display only; stored values correct | Not planned |
| D6 | `ddl-auto=none` needs `schema.sql` before first start | Fresh clone cannot start on an empty schema | Week 17 release config |
| D7 | Week 8 leftovers (`pet`, `student`, `app_user`, …) remain in `infoman1_week8` | None; separate tables, never touched | Leave untouched |
| D8 | INFOMAN1 folders — resolved through week 15 | — | — |
| D10 | Pessimistic row lock serialises salary changes for one employee | Second request waits briefly; nothing lost | Accepted; optimistic locking is the alternative |
| D11 | No account lockout or rate limiting on login | Repeated guesses are slowed by BCrypt, not blocked | Production hardening; out of scope here |
| D12 | Sessions are in memory | Restart signs everyone out; a second instance would not share sessions | Sticky sessions or a shared store if the app is ever clustered |
| D13 | `Secure` cookie flag is off locally | HTTP development only | Set `SESSION_COOKIE_SECURE=true` behind HTTPS |
| D14 | No password change / reset flow | Provisioning is a maintainer CLI step | Acceptable for fixed fictional test users |
| D15 | 30-minute idle timeout not waited out | Session loss simulated by clearing the cookie, which hits the same `401` path | Documented; behaviour confirmed by the simulation |

Deliberate decisions, not defects:

- **No object ownership.** `department` and `employee` are shared company records.
  A MANAGER may edit any employee, not only rows they created. Adding an owner
  filter would break the business rule; see `lecture.md` section 2.
- **Plain `CsrfTokenRequestAttributeHandler`.** The default XOR handler masks the
  token per response and is a common source of browser-only `403`s. Same-origin
  JSON client, so the plain handler keeps the contract readable; the trade-off is
  stated in the lecture.

---

## 8. INFOMAN1 link (dual-enrolled)

This branch is the application-layer half of Week 15. The database-privilege half
(separate `hr_app` / `hr_report` MySQL accounts, per-table grants, DDL denials,
revoke/restore drills) is in the INFOMAN1 repository:

- INFOMAN1 `week15/`: `access_control.sql`, `lecture.md`, `checkpoint.md`,
  `evidence/01`–`07`
- WEBDEV2 shared artefacts referenced there: `docs/week13/schema.sql`,
  `docs/week15/schema_security.sql`

`hr_app` is the same restricted account in both courses. Week 15 of INFOMAN1
created the grants; this branch is the application that runs under them, with
`SELECT` on `auth_user` only. The INFOMAN1 checkpoint links
<https://github.com/arcticWulf123/webdev2/tree/week15>.

---

## 9. Change log

| Commit | Change |
| --- | --- |
| `feat: session login with READER and MANAGER roles` | Spring Security, `auth_user` + grant, entity/repository/UserDetailsService, JSON 401/403 handlers, `SecurityConfig`, `AuthController`, provisioner |
| `feat: role-aware frontend with in-memory CSRF` | login/logout/me flow, CSRF header on writes, role-aware controls, session-expiry handling |
| `docs: week15 lecture, security matrix and checkpoint` | this file, `lecture.md`, `security_tests.md`, HTTP transcript and UI screenshots |

Built and verified with `.\mvnw.cmd clean package`, a live run as `hr_app` with
`ddl-auto=validate`, the eight-case HTTP matrix, a headless Chrome UI run, and SQL
count checks before and after every denial.

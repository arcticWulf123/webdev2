# Week 15 security tests — executed results

Every case below was run against the real application, not simulated. The raw
transcript is `evidence/security-matrix.txt`; the UI screenshots are
`evidence/ui-01-login.png` … `ui-03-manager.png`.

- **Server:** Spring Boot 4.1.1 (Spring Security 7.1.1) on `http://127.0.0.1:8081`
- **Database:** MySQL 9.7.2, schema `infoman1_week8`
- **Runtime account:** `hr_app@localhost` (not `root`), `ddl-auto=validate`
- **Test identities:** `reader` (READER) and `manager` (MANAGER) — fictional local users
- **Baseline rows:** 7 departments / 15 employees / 20 ledger rows
- **Redaction:** no password, password hash, session id or CSRF token appears in
  the transcript. The login body prints `"password":"<redacted>"`; the CSRF token
  prints as "received, value intentionally not printed"; the `Set-Cookie` line is
  reduced to `JSESSIONID=<redacted>`.

## How the requests were made

Each login is a real two-step flow, because a write needs both the session cookie
and the CSRF token:

```text
GET  /api/auth/csrf          -> { headerName, token }   (cookie jar starts here)
POST /api/auth/login         -> 200 + JSESSIONID, session id rotates
GET  /api/auth/csrf          -> new token for the authenticated session
```

`curl.exe` keeps the cookie jar (`-b` / `-c`). The token is sent back in the
`X-CSRF-TOKEN` header on every mutation. Requests that are supposed to prove a
**role** denial carry the valid token; only the CSRF cases deliberately omit or
corrupt it. That distinction is the whole point — a missing CSRF token also
returns `403`.

## The eight required scenarios

| # | Scenario | Identity | Session | CSRF | Request | Status | Body / UI | DB before → after |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | Anonymous protected read | none | none | none | `GET /api/employees` | `401` | `Authentication required` | untouched (request rejected before any query) |
| 2 | Valid login | `reader`, `manager` | new | valid | `POST /api/auth/login` | `200` | `{"username":"reader","role":"READER"}` / `{"username":"manager","role":"MANAGER"}` | unchanged |
| 3 | Invalid password | `reader` + wrong password | none created | valid | `POST /api/auth/login` | `401` | `Invalid username or password`; follow-up `GET /api/auth/me` is `401` | unchanged |
| 4 | READER reads | `reader` | valid | n/a (GET) | list, detail, departments, salary history | `200` ×4 | real rows returned (15 employees, 7 departments) | unchanged |
| 5 | READER mutations | `reader` | valid | **valid** | `POST /api/departments`, `PUT /api/employees/1`, `DELETE /api/employees/1`, `POST /api/employees/1/salary-changes` | `403` ×4 | `You do not have permission to perform this action` | `7/15/20 → 7/15/20` |
| 6 | MANAGER mutations | `manager` | valid | **valid** | department create/rename/delete; employee create/update/delete; salary change | `201` / `200` / `204` / `201` | new id + row data returned each time | created rows then removed; back to `7/15/20` |
| 7 | Missing and invalid CSRF | `manager` | valid | **none**, then **garbage** | `POST /api/departments` ×2 | `403` ×2 | `Missing or invalid CSRF token` | `7/15/20 → 7/15/20` |
| 8 | Logout invalidation | `manager` | valid → destroyed | valid | `POST /api/auth/logout`, then `GET /api/employees`, `GET /api/auth/me` with the old cookie | `204`, then `401`, `401` | `Authentication required` | unchanged |

## Case-by-case notes

### Case 1 — anonymous read

No cookie jar at all. The `JsonAuthEntryPoint` answers with JSON instead of an
HTML redirect or a `WWW-Authenticate` popup:

```json
{"status":401,"message":"Authentication required"}
```

### Case 2 — valid login and session rotation

The login response carries a new `JSESSIONID`. `ChangeSessionIdAuthenticationStrategy`
means the id before login is **not** the id after login (session-fixation
defence), and `CsrfAuthenticationStrategy` drops the old CSRF token, so the
frontend fetches a fresh one. The body is a `CurrentUserResponse` — username and
role only. No `password` or `$2a$…` hash appears in any response body (the script
checks this and reports `0`).

### Case 3 — wrong password

The valid CSRF token proves the `401` is an authentication failure, not a CSRF
failure. A failed login leaves no authenticated session: the immediately
following `/api/auth/me` with the same jar is also `401`.

### Case 4 — READER reads

READER is the audit/report role. It gets the employee page (`totalElements 15`),
a detail row, the 7-department array and the salary history. No mutation is
attempted here; that is case 5.

### Case 5 — READER mutation denied by the backend

This is the important case: the reader session is real and the CSRF token is
real. The only reason for the `403` is the role check:

```text
POST   /api/departments                  -> 403  You do not have permission…
PUT    /api/employees/1                  -> 403  You do not have permission…
DELETE /api/employees/1                  -> 403  You do not have permission…
POST   /api/employees/1/salary-changes   -> 403  You do not have permission…
counts before: 7/15/20
counts after : 7/15/20
```

The UI also hides these controls for READER (`ui-02-reader.png`), but this test
never used the UI. A direct `curl` with a stolen-looking cookie is rejected the
same way, which is the requirement.

### Case 6 — MANAGER mutations

All the operations READER was denied:

| Operation | Result |
| --- | --- |
| `POST /api/departments` `Week15 Evidence Dept` | `201`, id 27 |
| `PUT /api/departments/27` rename | `200` |
| `DELETE /api/departments/27` | `204` |
| `POST /api/employees` `W15A` | `201`, id 19 |
| `PUT /api/employees/19` title + status | `200` |
| `DELETE /api/employees/19` | `204` (only the opening `HIRE` row existed) |
| `POST /api/employees` `W15B` | `201`, id 20 |
| `POST /api/employees/20/salary-changes` `+1500 RAISE` | `201`, `currentSalary 41500.00` |
| `DELETE /api/employees/20` | `409` — the Week 14 delete guard still applies |

The last row is deliberate: **authorization does not replace business rules**.
MANAGER is allowed to call DELETE, and the request still fails with `409` because
the employee now has post-hire salary history. Week 14 behaviour is intact.

Cleanup removes `W15B` and its ledger row as the maintainer (root), then the row
counts are back at `7/15/20`, identical to the baseline.

### Case 7 — CSRF with a valid MANAGER session

```text
POST /api/departments  (no CSRF header)      -> 403  Missing or invalid CSRF token
POST /api/departments  (invalid CSRF token)  -> 403  Missing or invalid CSRF token
counts before: 7/15/20
counts after : 7/15/20
```

Both requests were authenticated as MANAGER. Without this case one could
misread case 5's `403`s as CSRF failures. The different `message` field is what
separates them: role denial says "You do not have permission…", CSRF denial says
"Missing or invalid CSRF token".

### Case 8 — logout

`POST /api/auth/logout` returns `204` and invalidates the session server-side. The
same cookie jar then gets `401` for `/api/employees` and `/api/auth/me`. Logout is
not "hide the page in JavaScript"; the session is gone on the server.

## UI verification

Driven by Chrome (headless) through the real pages, not by calling the API
directly. Output of the run:

```text
ok - anonymous sees the sign-in panel
ok - anonymous cannot see the app content
ok - reader reaches the app
ok - reader role shown
ok - reader cannot see create/edit section
ok - reader sees employee rows (5)
ok - reader cannot see the salary form
ok - reader cannot see the edit button
ok - logout returns to the sign-in panel
ok - manager role shown
ok - manager sees create/edit section
ok - manager created a department through the UI
ok - department shows in the manager list
ok - manager deleted the department through the UI
ok - a lost session returns to the sign-in panel
UI FLOW PASSED
```

| Screenshot | Shows |
| --- | --- |
| `ui-01-login.png` | signed out: only the sign-in card, no records |
| `ui-02-reader.png` | READER signed in: records visible, no create/edit section, role chip `READER` |
| `ui-03-manager.png` | MANAGER signed in: create/edit section and Delete buttons visible, role chip `MANAGER` |

The role-aware controls are UX only. The backend cases above are what actually
enforce the rule.

## Week 14 regression

The same MANAGER session re-ran the whole Week 14 write workflow (case 6):
create → update → delete for department and employee, plus a salary change and
the guarded delete. It still returns `201` / `200` / `204` / `409` as designed.
The list, detail, department list and salary history still return the seeded
rows. Nothing in Week 14 regressed.

## Secret and data checks

```text
login/me/list/detail bodies containing 'password' or a BCrypt hash : 0
provisioned hash prefix observed in SQL (maintainer check)          : $2a$, length 60
final counts (department/employee/salary_changes)                   : 7/15/20
v_employee_salary                                                   : 15 rows, total drift 0.00
```

The application account `hr_app` has `SELECT` on `auth_user` only; it cannot
insert, update or delete users. Provisioning is a separate maintainer step (see
`checkpoint.md`, section 2).

## What is not covered here

- **Rate limiting and account lockout** around repeated failed logins — not
  implemented, recorded as a limitation.
- **The 30-minute idle timeout** was not waited out; session loss was simulated by
  clearing the cookie, which exercises the same `401` → sign-in path.
- **Password change / reset** — none, by design; accounts are provisioned by the
  maintainer.

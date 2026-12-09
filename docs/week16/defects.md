# Week 16 defects

Numbering continues from the Week 15 list (D1–D15). Two defects were found by
the Week 16 test work and both are fixed. Section 3 records what was investigated
and deliberately **not** changed.

---

## D16 — SQL logging enabled in the shipped profile

| Field | Value |
| --- | --- |
| Severity | Medium (information disclosure, log noise, I/O) |
| Found by | reading `application.properties` while preparing the test profiles |
| Status | Fixed |
| Regression evidence | `evidence/d16-before.txt`, `evidence/live-checks.log` |

### Symptom

The default profile printed every SQL statement:

```properties
spring.jpa.show-sql=true
spring.jpa.properties.hibernate.format_sql=true
```

A create request produced a formatted `insert into employee (...)` block, plus a
`select` for the department and the `auth_user` lookup at login. Table names,
column names and the shape of every query went to standard output.

### Why it is a defect, not a preference

`show-sql` is a debugging aid. Shipping it on means:

- **disclosure** — anyone who can read the logs learns the schema, including
  `auth_user.password_hash` and the salary columns, without database access;
- **volume** — one page load is several multi-line statements, which buries real
  errors;
- **cost** — formatting and writing every statement is avoidable I/O.

It is also a trap: the next person who needs to debug turns on
`org.hibernate.orm.jdbc.bind=TRACE` in the same file and starts printing salary
values and password hashes.

### Fix

The shipped file is quiet:

```properties
spring.jpa.show-sql=false
```

A separate profile turns logging back on for local work:

```properties
# application-dev.properties
spring.jpa.show-sql=true
spring.jpa.properties.hibernate.format_sql=true
logging.level.org.hibernate.orm.jdbc.bind=info
```

Run it with `--spring.profiles.active=dev`. The bind-parameter level is pinned to
`info` with a comment saying why, so enabling it is a visible decision.

### Verification

| Check | Before | After |
| --- | --- | --- |
| `Hibernate:` lines during a create, shipped profile | many | **0** |
| `Hibernate:` lines after one list request, `dev` profile | n/a (no profile) | **8** |

The feature still exists; it moved behind an explicit switch. All 22 JUnit tests
and the browser suite still pass with the new default.

---

## D17 — an expired session was reported as a permission failure

| Field | Value |
| --- | --- |
| Severity | High (users cannot recover; misleading security signal) |
| Found by | browser case 12 during acceptance-test design |
| Status | Fixed |
| Regression evidence | `evidence/d17-before-handler.java`, `evidence/live-checks.log`, browser `12-expired-session.png` |

### Symptom

With no session, a write returned:

```
HTTP/1.1 403
{"status":403,"message":"Missing or invalid CSRF token"}
```

The page only reacts to `401` (it re-checks `/api/auth/me` and shows the sign-in
form), so the user saw a red "Missing or invalid CSRF token" and stayed on a page
that could no longer save anything.

Reproduction, before the fix:

```powershell
curl.exe -i -X POST -H 'Content-Type: application/json' `
  -d '{"empCode":"X1"}' http://127.0.0.1:8082/api/employees
# 403 {"status":403,"message":"Missing or invalid CSRF token"}
```

### Root cause

Filter order, not a coding mistake. `CsrfFilter` runs **before**
`AnonymousAuthenticationFilter` and `AuthorizationFilter`:

```
SecurityContextHolderFilter -> CsrfFilter -> ... -> AnonymousAuthenticationFilter -> AuthorizationFilter
```

For an expired session there is no `Authentication` in the context yet, so:

1. the request has no valid CSRF token (the page's token belonged to the old
   session);
2. `CsrfFilter` rejects it and calls the access-denied handler;
3. the old handler always wrote `403`, whatever the authentication state;
4. the client only redirects on `401`.

The result is a "forbidden" answer to a "you are signed out" problem.

### Fix

`JsonAccessDeniedHandler` now distinguishes the two cases:

```java
if (accessDeniedException instanceof CsrfException && isAnonymous()) {
    write(response, 401, "Authentication required");
    return;
}
write(response, 403, "Missing or invalid CSRF token");
```

`isAnonymous()` treats a `null` authentication, an
`AnonymousAuthenticationToken`, or an unauthenticated token as signed out. At
CSRF time a session-less request has a `null` authentication, which is the case
that matters.

Why not return `401` for every CSRF failure? Because a **signed-in** user with a
wrong token has a real security problem (stale token, forged request, broken
client) and must keep the explicit `403` message. The split is what makes the
signal useful.

### Verification

| Case | Before | After |
| --- | --- | --- |
| Anonymous write, no token | `403` CSRF | **`401` Authentication required** |
| MANAGER write, no token | `403` CSRF | `403` CSRF (unchanged) |
| Expired session, click Save in the UI | red CSRF error, stuck | **sign-in form, "Your session has expired"** |

Tests: `anonymousMutationGets401NotCsrf403` (new) and
`managerWithoutCsrfGets403CsrfMessage` (unchanged, proves the split); browser
case B15 proves the user-visible behaviour.

### Known limitation

A **signed-in** user whose CSRF token was rotated by a login in another tab still
gets `403` and no automatic retry. The page can recover by reloading, which
fetches a fresh token. Fixing that properly needs a one-shot "refresh token and
retry" path in `api.js`; it is recorded here rather than hidden. It is not the
expired-session case this defect was about.

---

## 3. Investigated and *not* changed (non-defects)

The test design assumed three pagination bugs. Measuring them showed the
framework already handles all three, so the code was left alone and a test now
pins the real behaviour.

| Hypothesis | Measured | Verdict |
| --- | --- | --- |
| `GET /api/employees?page=-1` → `500` from `PageRequest.of(-1, …)` | `200`, `number = 0` | Not a defect: Spring's pageable resolver clamps a negative page to the first page |
| `?size=0` / `?size=-1` → `500` | `200`, default size | Not a defect: a non-positive size falls back to the default |
| `?sort=notacolumn` → `500` | `400 {"message":"Invalid sort field 'notacolumn'"}` | Not a defect: `GlobalExceptionHandler.handleInvalidSort` already maps it |

An early PowerShell reading showed an empty body for the `sort` case. Reading the
raw response stream showed the JSON was there; `Invoke-WebRequest` was not
surfacing the error body. Lesson: confirm a defect with a second tool before
"fixing" it.

`MAX_PAGE_SIZE = 100` still caps the page size in the controller, and that
behaviour is covered indirectly by the list tests.

---

## 4. Open limitations carried forward

| # | Item | Impact | Plan |
| --- | --- | --- | --- |
| D1, D4–D7, D10–D15 | see `docs/week15/checkpoint.md` | unchanged | unchanged |
| D18 | A signed-in user with a rotated CSRF token must reload to recover | one failed save, then reload works | add refresh-and-retry in `api.js` if multi-tab use matters |
| — | The browser suite mutates its database | must re-run `test_db_setup.ps1` before each browser run | documented in `test_report.md`; the seed reset is one command |

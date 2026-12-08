# Week 15 lecture - F3: Authentication and Authorization

Week 14 made the application change data safely. Week 15 answers a different
question: **who is allowed to make those changes at all?**

Until this week every endpoint was open. A hidden button was the only thing
stopping a reader from deleting a record, and anyone with the URL could send the
request directly. This week adds a login, two application roles, server-side
enforcement on every mutation, BCrypt password storage, and CSRF protection
without giving up the Week 14 CRUD.

- Application: <https://github.com/arcticWulf123/webdev2/tree/week15> (Spring Boot at that branch root)
- Database: `infoman1_week8` (the Week 13 schema plus one new table, `auth_user`)
- Server: MySQL 9.7.2, InnoDB; the app connects as `hr_app@localhost`, never `root`
- Domain: unchanged - `department` -> `employee` -> `salary_changes`

---

## 1. Authentication vs authorization

Two questions, often confused:

| Question | Name | Answered by |
| --- | --- | --- |
| Who is this? | authentication | verifying a username and password |
| What may this person do? | authorization | a role check at the request/service boundary |

Three things that are **not** authentication or authorization on their own:

| Thing | What it really does | Why it is not enough |
| --- | --- | --- |
| A hidden Delete button | improves UX | curl ignores the DOM |
| CORS | controls which browser origins may read a response | a server-to-server request has no origin check |
| MySQL grants | controls what the app's database connection may run | every application user shares the `hr_app` connection |

The fourth layer is the **application user**. A person logs in as `reader` or
`manager`; the backend still uses one database account (`hr_app`) for all of
them. Grants and roles work at different levels and neither replaces the other.

> This week is the application layer. The database layer (separate `hr_app` and
> `hr_report` MySQL accounts, per-table grants, DDL denials) was delivered in the
> INFOMAN1 `week15` folder and is cross-referenced in the checkpoint.

---

## 2. Permission matrix

Written before the code, not reconstructed from it:

| Capability | Endpoint(s) | READER | MANAGER | Anonymous |
| --- | --- | --- | --- | --- |
| Sign in | `POST /api/auth/login` | yes | yes | yes |
| Get a CSRF token | `GET /api/auth/csrf` | yes | yes | yes |
| Current user | `GET /api/auth/me` | yes | yes | no (401) |
| List / detail employees | `GET /api/employees`, `GET /api/employees/{id}` | yes | yes | no (401) |
| Salary history | `GET /api/employees/{id}/salary-changes` | yes | yes | no (401) |
| List / detail departments | `GET /api/departments` | yes | yes | no (401) |
| Create / update / delete department | `POST/PUT/DELETE /api/departments` | no (403) | yes | no (401) |
| Create / update / delete employee | `POST/PUT/DELETE /api/employees` | no (403) | yes | no (401) |
| Apply a salary change | `POST /api/employees/{id}/salary-changes` | no (403) | yes | no (401) |
| Sign out | `POST /api/auth/logout` | yes | yes | harmless |

`READER` is a report/audit role: it can inspect everything but change nothing.
`MANAGER` is the HR operator role. Both are ordinary application roles; neither
is a MySQL account.

### Why there is no object-ownership rule

`department` and `employee` are **shared company records**, not rows owned by
the user who created them. A manager may correct any employee, not only the ones
they entered, because that is the business requirement. There is therefore no
`owner_id` column and no ownership filter.

If records were user-owned (for example a personal notes app), the rule would
have to be enforced in the query, not in the UI:

```java
// Sketch only: the repository query must be scoped to the caller.
findByIdAndOwnerId(id, currentUserId);   // and update/delete use the same pair
```

A role alone would not be enough then: two READERs must not read each other's
private rows either. This project explicitly does not need that rule, and the
checkpoint records the decision.

---

## 3. Session choice: server-side sessions, not tokens

Two common designs:

| | Server session (chosen) | Bearer token / JWT |
| --- | --- | --- |
| Where state lives | server (`HttpSession`) | inside the token |
| Browser storage | `HttpOnly` cookie | usually `localStorage` or memory |
| Logout | delete the session on the server | needs revocation or short expiry |
| XSS impact | JavaScript cannot read the cookie | a stolen token is usable until expiry |
| Best fit | one server-rendered origin | separate API clients / mobile |

This is one Spring Boot application serving the static page and the API from
the same origin, so the session baseline is the simplest sound choice. There is
no homemade token cryptography to review.

What the session does:

1. Login is verified by Spring Security's `AuthenticationManager`.
2. The `Authentication` is stored in the `HttpSession` by
   `HttpSessionSecurityContextRepository`.
3. The browser receives `JSESSIONID` as an `HttpOnly` cookie.
4. Every later request is authenticated by `SecurityContextHolderFilter`.
5. Logout invalidates the session and deletes the cookie.

Cookie settings (`application.properties`):

```properties
server.servlet.session.timeout=30m
server.servlet.session.cookie.http-only=true
server.servlet.session.cookie.same-site=lax
server.servlet.session.cookie.secure=${SESSION_COOKIE_SECURE:false}
```

`HttpOnly` blocks JavaScript from reading the cookie (an XSS bug cannot steal
the session id). `SameSite=Lax` stops another site from silently posting the
cookie. `Secure` must be `true` under HTTPS; it is parameterised so local HTTP
still works and the production setting is not forgotten.

Evidence shows the login response's `Set-Cookie` with `HttpOnly; SameSite=Lax`,
with the session id redacted.

---

## 4. Passwords

Stored as a BCrypt hash, never plaintext and never reversible encryption.

| Property | Value |
| --- | --- |
| Encoder | `BCryptPasswordEncoder` (Spring Security's `PasswordEncoder` abstraction) |
| Stored value | `$2a$...`, 60 characters, in `auth_user.password_hash` |
| Hash is | deliberately slow, salted, one-way |
| Verification | the encoder compares the submitted password with the stored hash |
| Returned by the API | never |
| Logged | never (the entity's `toString()` omits the hash) |

BCrypt is **adaptive**: the cost factor can be raised as hardware gets faster,
and old hashes still verify. A plain SHA-256 would be fast and salt-free unless
handled carefully; BCrypt handles both concerns.

Account provisioning is a local, documented process, not a public signup:

```powershell
$env:DB_USER="root"                        # maintainer: may write auth_user
$env:PROVISION_READER_PASSWORD="<local>"
$env:PROVISION_MANAGER_PASSWORD="<local>"
java -jar target\taskmanager-0.0.1-SNAPSHOT.jar --spring.profiles.active=provision
```

The `provision` profile reads passwords from environment variables, hashes them,
and writes only the hash. It is idempotent: re-running updates the two test
accounts instead of duplicating them. The runtime account `hr_app` has `SELECT`
on `auth_user` only, so the application cannot create users or promote itself.

A public registration payload never chooses a role. Even if a client posted
`{"username":"x","password":"y","role":"MANAGER"}`, the request DTO has no role
field, and the stored role comes from the provisioner.

---

## 5. CSRF vs CORS - different threats

| | CSRF (cross-site request forgery) | CORS (cross-origin resource sharing) |
| --- | --- | --- |
| Attack | another site makes the browser send an authenticated request | a script on another origin reads a response |
| Browser behaviour | cookies are attached automatically | responses are hidden unless the server allows the origin |
| Protection here | a per-session token required on mutations | same-origin deployment, so no CORS config is needed |
| A token replaces it? | - | no: CORS never authenticates a request |

CSRF works because authentication is **ambient**: the browser attaches the
session cookie without asking the page. A malicious page can therefore submit a
form to `POST /api/employees`. The defence is a value the attacker cannot read:
the CSRF token.

This project uses Spring Security's session CSRF repository and exposes the
current token:

```java
@GetMapping("/csrf")
public CsrfResponse csrf(HttpServletRequest request) {
    CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
    return new CsrfResponse(token.getHeaderName(), token.getToken());
}
```

Token lifecycle:

```text
page load  -> GET /api/auth/csrf      -> token A in memory
login      -> POST login + token A    -> session id rotates, token A cleared
           -> GET /api/auth/csrf      -> token B
mutations  -> send header + token B
logout     -> session invalidated
           -> GET /api/auth/csrf      -> token C for the anonymous session
```

The token is kept in a JavaScript closure (memory). It is never written to
`localStorage`, which is readable by any script on the page. A reload asks the
server again; nothing is copied forward.

The configuration uses `CsrfTokenRequestAttributeHandler`, which returns the
**raw** token. The default XOR handler masks the token on every response, which
is safer against some compression attacks but is a classic cause of "the token
works in Postman and fails in the browser". For a same-origin JSON client the
plain handler keeps the contract simple; the lecture notes this trade-off rather
than hiding it.

---

## 6. The security configuration, annotated

The whole request rule set lives in one bean:

```java
http
  .csrf(csrf -> csrf
      .csrfTokenRepository(csrfTokenRepository)
      .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
  .authorizeHttpRequests(auth -> auth
      .requestMatchers("/", "/index.html", "/favicon.ico", "/error").permitAll()
      .requestMatchers("/css/**", "/js/**").permitAll()
      .requestMatchers("/api/auth/csrf", "/api/auth/login").permitAll()
      .requestMatchers("/api/**").authenticated()
      .anyRequest().permitAll())
  .exceptionHandling(ex -> ex
      .authenticationEntryPoint(authEntryPoint)    // 401 JSON
      .accessDeniedHandler(accessDeniedHandler))   // 403 JSON
  .formLogin(AbstractHttpConfigurer::disable)
  .httpBasic(AbstractHttpConfigurer::disable)
  .requestCache(AbstractHttpConfigurer::disable)
  .sessionManagement(session -> session
      .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
  .logout(logout -> logout
      .logoutUrl("/api/auth/logout")
      .logoutSuccessHandler((req, res, auth) -> res.setStatus(204))
      .invalidateHttpSession(true)
      .clearAuthentication(true)
      .deleteCookies("JSESSIONID"));
```

Line by line, what matters:

- **`csrf(...)`** keeps CSRF on. It is not disabled to make `fetch` work; the
  frontend sends the header instead.
- **Public matchers are minimal**: the page, its static assets, the CSRF
  bootstrap and login. Everything under `/api/**` requires a session.
- **`anyRequest().permitAll()`** only reaches non-API paths (unknown static
  paths return 404). It does not open the API.
- **`formLogin` and `httpBasic` are off** because both produce non-JSON
  responses (an HTML redirect or a browser popup) that break `fetch`.
- **`requestCache` is off** so a 401 does not store a redirect target.
- **`IF_REQUIRED`** creates a session when one is needed (CSRF or login) and not
  before.
- **Logout** is Spring Security's filter, not a controller: it invalidates the
  session and returns `204`.

Role checks sit at the controller boundary, so a direct request cannot bypass
them:

```java
@PreAuthorize("hasRole('MANAGER')")
@PostMapping
public ResponseEntity<EmployeeResponseDTO> create(...) { ... }
```

`@EnableMethodSecurity` turns those annotations on. `roles("MANAGER")` in the
`UserDetailsService` becomes the authority `ROLE_MANAGER`, which is what
`hasRole('MANAGER')` expects.

### Why a 403 could have become a 500

`GlobalExceptionHandler` has a catch-all `@ExceptionHandler(Exception.class)`.
Method security throws `AuthorizationDeniedException` while the controller
method is being invoked, so without an explicit handler the catch-all would turn
a denial into `500`. The handler below keeps it a real `403`:

```java
@ExceptionHandler(AccessDeniedException.class)
public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
    return ResponseEntity.status(403)
        .body(new ErrorResponse(403, "You do not have permission to perform this action", null));
}
```

Filter-level denials (anonymous, bad CSRF) never reach the controller; they go
to the JSON entry point or the JSON access-denied handler.

---

## 7. Reading a denial correctly

A correct security test has to tell three similar-looking failures apart:

| Status | Meaning | How to tell |
| --- | --- | --- |
| `401` | no valid session | "Authentication required", or "Invalid username or password" |
| `403` + role message | valid session, role too low | "You do not have permission to perform this action" |
| `403` + CSRF message | valid session, token missing/wrong | "Missing or invalid CSRF token" |

This matters because **a missing CSRF token also returns 403**. If role tests
forget the token, every write fails and the report can pretend authorization
works when CSRF alone caused the failure. The evidence fixes the distinction:
every READER mutation and every MANAGER mutation carried a valid token; only the
CSRF cases deliberately omitted it.

Denials were also checked against the database: `department`, `employee` and
`salary_changes` counts were identical before and after the READER attempts and
the CSRF attempts.

---

## 8. Reproducing

```powershell
# 1. Schema: the Week 13 objects, then the Week 15 auth table and grant.
mysql -h 127.0.0.1 -P 3307 -u root < docs\week13\schema.sql
mysql -h 127.0.0.1 -P 3307 -u root < docs\week13\seed.sql
mysql -h 127.0.0.1 -P 3307 -u root < docs\week13\view.sql
mysql -h 127.0.0.1 -P 3307 -u root < docs\week15\schema_security.sql

# 2. Provision fictional test users (maintainer credentials, local passwords).
$env:DB_URL="jdbc:mysql://127.0.0.1:3307/infoman1_week8?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER="root"
$env:DB_PASSWORD="<maintainer password>"
$env:PROVISION_READER_PASSWORD="<local test password>"
$env:PROVISION_MANAGER_PASSWORD="<local test password>"
.\mvnw.cmd package -DskipTests
java -jar target\taskmanager-0.0.1-SNAPSHOT.jar --spring.profiles.active=provision

# 3. Normal run: restricted runtime account, schema validation on.
$env:DB_USER="hr_app"
$env:DB_PASSWORD="<runtime password>"
java -jar target\taskmanager-0.0.1-SNAPSHOT.jar `
  --server.port=8081 --spring.jpa.hibernate.ddl-auto=validate
```

---

## 9. Evidence map

| File | What it proves |
| --- | --- |
| `evidence/security-matrix.txt` | the eight scenarios end to end, with status, body, CSRF context and row counts |
| `evidence/ui-01-login.png` | anonymous visitor sees only the sign-in panel |
| `evidence/ui-02-reader.png` | READER sees records but no create/edit section |
| `evidence/ui-03-manager.png` | MANAGER sees the mutation controls |

Details and the per-case interpretation are in `security_tests.md`.

---

## 10. What is still open

- **No password change or reset flow.** Provisioning is a maintainer CLI step.
- **No rate limiting or account lockout.** Repeated wrong passwords are slowed by
  BCrypt, not blocked. That is a real gap for a production login.
- **Sessions are in memory.** Restarting the app signs everyone out and a second
  instance would not share sessions. Fine for one local process; a cluster needs
  sticky sessions or a shared session store.
- **`Secure` is off locally** because development is HTTP; it must be on behind
  HTTPS. The setting is already parameterised.
- **Shared records, no ownership.** Deliberate; see section 2.
- **The 30-minute timeout was not waited out.** Session loss was simulated by
  clearing the cookie, which exercises the same `401` -> sign-in path.

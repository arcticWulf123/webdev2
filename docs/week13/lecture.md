# Week 13 — F1: Connected Foundation

Connecting the Spring Boot API to MySQL and adding a vanilla HTML/CSS/JavaScript
read interface in front of it.

The finals brief requires the database to come from **Week 8**, so the Week 8
normalization exercise (`infoman1_week8`) is finished here as an HR / payroll
system instead of a separate catalog. The midterm Product Catalog API was the
starting code; it was renamed to the new domain rather than rebuilt.

- **Branch:** `week13` (created from `midterm`)
- **Application root:** repository root — `pom.xml`, `mvnw.cmd` and the frontend
  in `src/main/resources/static/` all live at the top level
- **Database:** MySQL 9.7.2, schema `infoman1_week8`

---

## 1. Baseline audit — what already worked before this week

The midterm project was already a working Spring Boot API. Week 13 did not
rebuild the layers; it changed where the data lives, renamed the domain, and
added a browser in front of it.

| Layer | Artifact at start of week 13 | State |
| --- | --- | --- |
| Domain model | `Category`, `Product`, `ProductStatus` | Working |
| Persistence | `CategoryRepository`, `ProductRepository` (Spring Data JPA) | Working |
| Business rules | `CategoryService`, `ProductService` | Working, `@Transactional` |
| Request/response shapes | four DTO records | Working |
| HTTP layer | `ProductController`, `CategoryController` | Working |
| Validation | `jakarta.validation` annotations on request DTOs | Working |
| Error contract | `GlobalExceptionHandler`, `ErrorResponse` | Working — 400 / 404 / 409 / 500 |
| Pagination | `Pageable` with a 100-row cap in `ProductController` | Working |
| Contract tests | `docs/product-catalog.postman_collection.json` | 22 requests, 51 assertions |
| Persistence target | **H2 in-memory** | Wrong for the finals |
| Domain source | standalone product catalog | Not a Week 8 database |
| Third domain table | none | Missing |
| Frontend | none | Missing |

Four gaps, therefore: persistence, a Week 8 database, a third related table, and
the read interface.

---

## 2. What changed this week

1. **Persistence moved from H2 to MySQL.** `mysql-connector-j` is the runtime
   driver; H2 is now `test` scope only. Credentials come from `DB_URL` /
   `DB_USER` / `DB_PASSWORD` environment variables, with
   `application.properties.example` documenting the shape.
2. **The domain was renamed to the Week 8 HR data.** `Category` → `Department`,
   `Product` → `Employee`, `ProductStatus` → `EmploymentStatus`
   (`ACTIVE` / `ON_LEAVE` / `INACTIVE`). The Week 8 `employee` table held only
   `(id, department_id)`; the Week 8 backup table holds the flat source rows.
3. **The Week 8 normalization was completed** with `docs/week13/schema.sql`:
   `employee` gains its real columns plus the foreign key the original table was
   missing, and a third table `salary_changes` is added.
4. **Seed data** (`docs/week13/seed.sql`) is generated from
   `employee_week8_backup` with `INSERT … SELECT … JOIN department`, so the demo
   rows are the Week 8 data rather than invented values.
5. **A join-based view** (`docs/week13/view.sql`) is added — required by the
   INFOMAN1 track — and doubles as an integrity check.
6. **A vanilla frontend** in `src/main/resources/static/` is served by Spring
   Boot from the same origin as the API.
7. **`ddl-auto` changed from `update` to `none`.** The schema is now owned by
   `schema.sql`, so Hibernate can no longer invent a different shape at startup.

Preserved: the Controller → Service → Repository layering, the DTO boundary, the
error contract and the paging behaviour. Only names and field meanings changed.

---

## 3. Architecture and data flow

```mermaid
flowchart LR
    subgraph Browser
        HTML["index.html<br/>structure only"]
        APP["app.js<br/>state + DOM rendering"]
        API["api.js<br/>getJson(path)"]
        CFG["config.js<br/>window.API_BASE"]
    end

    subgraph "Spring Boot :8080"
        CTRL["EmployeeController /<br/>DepartmentController"]
        SVC["EmployeeService /<br/>DepartmentService"]
        REPO["Repositories<br/>(Spring Data JPA)"]
        DTO["Response DTOs"]
    end

    DB[("MySQL 9.7<br/>infoman1_week8")]

    CFG -.-> API
    HTML --> APP
    APP --> API
    API -->|"fetch GET /api/employees"| CTRL
    CTRL --> SVC
    SVC --> REPO
    REPO -->|"SQL"| DB
    SVC -->|"entity → DTO"| DTO
    DTO -->|"JSON"| API
    API -->|"plain object"| APP
    APP -->|"textContent"| HTML
```

The three boundaries this diagram makes explicit:

- **Browser → API** is HTTP + JSON. The browser never sees an `Employee` entity
  and never touches MySQL.
- **Controller → Service → Repository** stays intact. The controller only
  translates HTTP to method calls; business rules and transaction boundaries
  live in the service.
- **Entity → DTO** happens inside the service, so lazy associations are resolved
  while the session is still open.

### Data model

```mermaid
erDiagram
    DEPARTMENT ||--o{ EMPLOYEE : employs
    EMPLOYEE   ||--o{ SALARY_CHANGES : records

    DEPARTMENT {
        bigint id PK
        varchar name UK
    }
    EMPLOYEE {
        bigint id PK
        char emp_code UK
        varchar first_name
        varchar last_name
        varchar job_title
        decimal salary
        date hire_date
        varchar status
        bigint department_id FK
    }
    SALARY_CHANGES {
        bigint id PK
        bigint employee_id FK
        decimal amount_change
        varchar reason
        datetime changed_at
    }
```

`salary_changes.amount_change` is signed: `+5000` is a raise, `-250` a
deduction, so `SUM(amount_change)` per employee equals the cached
`employee.salary`. That relationship is what makes the ledger table useful
rather than decorative, and it is the two-record workflow week 14 will implement
atomically.

### The Week 8 source

`employee_week8_backup` is a flat, denormalized table: one row per person with
the department name repeated as text, 500 rows, 5 departments, 15 job titles.
The seed script normalizes it:

```sql
INSERT INTO employee (emp_code, first_name, last_name, job_title, salary,
                      hire_date, status, department_id)
SELECT emp_code, first_name, last_name, job_title, salary, hire_date,
       UPPER(REPLACE(status, ' ', '_')) AS status,
       department_id
FROM (
  SELECT b.*, d.id AS department_id,
         ROW_NUMBER() OVER (PARTITION BY b.department ORDER BY b.emp_id) AS rn
  FROM employee_week8_backup b
  JOIN department d ON d.name = b.department
) ranked
WHERE rn <= 3;
```

`UPPER(REPLACE(status, ' ', '_'))` turns `On Leave` into `ON_LEAVE`, so the flat
text matches the Java enum and the `CHECK` constraint. Three people per
department keeps the list paged (5 per page) without filling the screen.

`IT` and `Marketing` exist in `department` but have no rows in the backup, so
they stay empty — which is exactly the empty-state test case.

### Request flow for the list view

1. `app.js` builds `/api/employees?page=0&size=5&departmentId=2`.
2. `api.js` calls `fetch` and rejects non-2xx responses as `ApiError`.
3. `EmployeeController.getAll` caps the page size at 100 and delegates.
4. `EmployeeService.findAll` picks `findAll` or `findByDepartmentId`, maps
   entities to `EmployeeResponseDTO`, and returns a `Page`.
5. Jackson serialises the `Page` — rows are in `content`, not at the top level.
6. `app.js` reads `page.content`, renders rows, and drives the pager from
   `page.number` / `page.totalPages`.

---

## 4. Endpoint contract table

| Method | Path | Parameters | Success | Errors |
| --- | --- | --- | --- | --- |
| GET | `/api/employees` | `page`, `size` (≤100), `sort`, `departmentId` (optional) | `200` `Page<EmployeeResponseDTO>` | `400` invalid page/size/sort |
| GET | `/api/employees/{id}` | path id | `200` `EmployeeResponseDTO` | `404` not found, `400` non-numeric id |
| POST | `/api/employees` | JSON `EmployeeRequestDTO` | `201` + `Location`, body `EmployeeResponseDTO` | `400` validation, `404` unknown `departmentId`, `409` duplicate `empCode` |
| PUT | `/api/employees/{id}` | path id + JSON body | `200` `EmployeeResponseDTO` | `400`, `404`, `409` |
| DELETE | `/api/employees/{id}` | path id | `204` | `404` |
| GET | `/api/departments` | none | `200` **raw array** of `DepartmentResponseDTO` | — |
| GET | `/api/departments/{id}` | path id | `200` `DepartmentResponseDTO` | `404` |
| POST | `/api/departments` | JSON `DepartmentRequestDTO` | `201` + `Location` | `400`, `409` duplicate name |
| PUT | `/api/departments/{id}` | path id + JSON body | `200` | `400`, `404`, `409` |
| DELETE | `/api/departments/{id}` | path id | `204` | `404`, `409` department still has employees |

Response shapes:

```json
// EmployeeResponseDTO
{ "id": 1, "empCode": "E2951", "firstName": "Mario", "lastName": "Gutierrez",
  "fullName": "Mario Gutierrez", "jobTitle": "Sales Manager", "salary": 107500.00,
  "hireDate": "2022-05-20", "status": "ACTIVE", "departmentId": 2,
  "departmentName": "Sales" }

// ErrorResponse
{ "status": 404, "message": "Employee not found with id: 9999",
  "timestamp": "2026-12-05T08:08:32Z", "errors": null }
```

### Why `page.content` matters

`GET /api/employees` returns a Spring `Page`, not an array:

```json
{
  "content": [ { "id": 1, "fullName": "Mario Gutierrez", "...": "..." } ],
  "empty": false,
  "first": true,
  "last": false,
  "number": 0,
  "size": 5,
  "totalElements": 15,
  "totalPages": 3
}
```

A client that does `for (const e of response)` renders nothing, because
`response` is an object. `app.js` therefore reads `page.content` and guards it:

```js
const rows = page.content;
if (!Array.isArray(rows)) throw new Error("Unexpected list response");
```

`GET /api/departments` is the opposite case — a raw array — so it is parsed
directly. Two endpoints on the same API with different top-level shapes is
normal; the contract table records which is which instead of assuming.

### Empty is not an error

A list request that matches nothing returns `200` with `"content": []` and
`"totalPages": 0`, not `404`. The frontend treats that as an empty state
("No employees match this department.") and renders no rows. `404` is reserved
for a missing individual record.

---

## 5. Origins and CORS

An **origin** is scheme + host + port. `http://localhost:5500` and
`http://localhost:8080` are different origins even though both are on the same
machine, because the ports differ.

The browser only allows a cross-origin `fetch` when the server answers with a
matching `Access-Control-Allow-Origin` header. That is CORS: a browser access
policy, enforced by the browser, not by the server and not by any login system.

**This project avoids the problem instead of configuring around it.** Spring
Boot serves `src/main/resources/static/index.html` at `http://localhost:8080/`,
and the API is at `http://localhost:8080/api/...`. Same scheme, same host, same
port — same origin, so there is no preflight and no CORS header anywhere in the
project.

The API base is still a setting rather than a hardcoded string:

```js
// js/config.js
window.API_BASE = "";
```

Empty means "same origin". If the frontend were later served from a separate dev
server, the change is one line plus a backend `@CrossOrigin` (or
`CorsConfigurationSource`) limited to that exact origin — never `*`, and never
`mode: "no-cors"`, which returns an opaque response whose body cannot be read.

Two things CORS is not:

- **Not authentication.** It does not stop `curl`, a script, or any non-browser
  client from calling the API.
- **Not authorisation.** It does not decide what a user may do. That is week 15.

A related detail: browser-delivered configuration is public. Anything in
`config.js` is readable in DevTools, which is why the database password lives in
the server's environment variables and never in frontend code.

---

## 6. DTO boundaries

The entity is never serialised to JSON. `EmployeeService` maps it explicitly:

```java
private static EmployeeResponseDTO toResponse(Employee employee) {
    return new EmployeeResponseDTO(
            employee.getId(),
            employee.getEmpCode(),
            employee.getFirstName(),
            employee.getLastName(),
            employee.getFullName(),
            employee.getJobTitle(),
            employee.getSalary(),
            employee.getHireDate(),
            employee.getStatus(),
            employee.getDepartment().getId(),
            employee.getDepartment().getName());
}
```

Three reasons this matters here:

1. **Lazy loading.** `Employee.department` is `FetchType.LAZY`. With
   `spring.jpa.open-in-view=false`, serialising the entity after the service
   transaction closes would throw `LazyInitializationException`. Mapping inside
   the transaction resolves `department.getName()` while the session is open.
2. **Shape control.** The frontend needs `departmentName`, which is not a column
   on `employee` — it is a value pulled through the relationship. The DTO
   decides that the list row shows the department name instead of a bare id.
3. **No entity graph leakage.** A `@ManyToOne` back-reference, or a future
   `@OneToMany` of salary changes, would appear in the JSON and could recurse.
   The DTO exposes exactly the eleven fields the contract table lists.

The same rule is why `SalaryChange` has **no** `@OneToMany` collection on
`Employee`: nothing needs to serialise it, so nothing can leak.

---

## 7. One real DevTools diagnosis

**Symptom.** Typing `9999` into "Load by employee ID" and pressing **Load** shows
"No employee exists with ID 9999." in amber. Is that the browser failing, or the
server?

**Investigation.** DevTools → Network, filter `Fetch/XHR`, then Load:

```
Name                      Status   Type   Initiator
9999                      404      fetch  api.js:20
```

Request: `GET http://localhost:8080/api/employees/9999` — no preflight
`OPTIONS`, because the request is same-origin.

Response headers: `Content-Type: application/json`.

Response body:

```json
{"status":404,"message":"Employee not found with id: 9999","errors":null,"timestamp":"..."}
```

**Reading it.** The row is not red-broken and the body is valid JSON, so this is
not a connection failure and not a CORS block. `404` with an
application-generated message means the request reached Spring, matched
`@GetMapping("/{id}")`, and `ResourceNotFoundException` was translated by
`GlobalExceptionHandler`. The database answered "no such row". So the defect, if
any, is not in the network layer — the record genuinely does not exist.

**Why the UI says something different from a generic failure.** `fetch` only
rejects when no response arrives. An HTTP `404` is a *successful* transport
carrying an error status, so `api.js` checks `response.ok` and throws an
`ApiError` that keeps the status:

```js
if (!response.ok) {
  throw new ApiError(detail || `Request failed (${response.status})`, response.status);
}
```

`app.js` then branches on it:

```js
if (error instanceof ApiError && error.status === 404) {
  setDetailStatus(`No employee exists with ID ${id}.`, "not-found");
} else {
  setDetailStatus(describe(error), "error");
}
```

That is the difference the screenshot shows: a 404 gets the specific
"no employee exists" message, while a stopped server gets "Cannot reach the
server. Is the Spring Boot app running?" — and only the second one shows the
**Retry** button, because retrying a 404 for a fixed id can never succeed.

Evidence: `docs/week13/evidence/06-not-found.png`.

---

## 8. Evidence index

| File | Shows |
| --- | --- |
| `evidence/01-list.png` | employee list, "Showing 5 of 15 employees.", Page 1 of 3 |
| `evidence/02-detail.png` | detail panel loaded from `GET /api/employees/1` |
| `evidence/05-empty.png` | IT department filter with zero employees, "No employees match this department." |
| `evidence/06-not-found.png` | 404 result for id 9999 |

Two screenshots are still to be taken by hand — `03-network.png` (DevTools →
Network → Response showing the `content` array) and `04-sql-crosscheck.png`
(the same employee id in the browser, the API JSON and the SQL result). See
`checkpoint.md` section 6 for the exact steps.

---

## 9. Limitations of this milestone

- The browser is **read-only**. No create/edit/delete forms — week 14.
- `salary_changes` has a table and an entity but no HTTP surface yet.
- No authentication or authorisation — week 15.
- `ddl-auto=none` means the schema must be created with `schema.sql` before
  first start. That is intentional, but it is not a migration strategy; a real
  deployment would use versioned migrations (Flyway or Liquibase).
- The Postman collection assumes an empty `employee` table, because it creates
  fixed codes and deletes fixed ids. `docs/week13/reset.sql` documents the
  required starting state.

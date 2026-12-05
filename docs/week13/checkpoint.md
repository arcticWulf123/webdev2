# Week 13 checkpoint — F1: Connected Foundation

- **Repository:** https://github.com/arcticWulf123/webdev2
- **Branch:** `week13`, created from `midterm` (`d3f5911`)
- **Application root:** repository root. `pom.xml`, `mvnw.cmd` and the frontend in
  `src/main/resources/static/` are all at the top level.
- **Persistence:** MySQL 9.7.2, schema `infoman1_week8` (H2 remains test-scope
  only)
- **Domain:** HR / payroll, built on the Week 8 database
  (`department` → `employee` → `salary_changes`)

Branch base note: `week13` was branched from `midterm` rather than `week11`.
The Week 10–11 Department API was superseded by the Product Catalog API built
for the midterm practical; that catalog has now been renamed onto the Week 8 HR
data. `week11` is untouched as a historical checkpoint.

---

## 1. Requirements → feature → test

| # | Requirement | Feature / file | Test | Result |
| --- | --- | --- | --- | --- |
| R1 | Employee list renders rows from the API's paged response | `static/js/app.js` — `loadEmployees()`, `renderRows()`; reads `page.content` | Open `/`, count rows against `totalElements` | Pass — 5 rows, "Showing 5 of 15 employees." |
| R2 | Paging is driven by the server's page metadata | `static/js/app.js` — `renderPager()`, `prev`/`next` handlers | Click Next/Previous, check `Page n of 3` and disabled states | Pass — page 3 shows 5 rows, Next disabled |
| R3 | Department filter loads from the non-paged department endpoint | `static/js/app.js` — `loadDepartments()`; `Array.isArray` guard | Open the dropdown, compare with `GET /api/departments` | Pass — 7 options plus "All departments" |
| R4 | Detail view loads a single record by id | `static/js/app.js` — `loadEmployee()`, `renderDetail()` | Click **View**, compare fields with `GET /api/employees/{id}` | Pass — matches for id 1 and id 14 |
| R5 | A missing id produces a clear not-found result, distinct from a transport failure | `static/js/api.js` — `ApiError` keeps `status`; `app.js` branches on `404` | Enter `9999`, press Load | Pass — "No employee exists with ID 9999.", no Retry button |
| R6 | Loading, empty and failed-request states are visible and safe | `app.js` — `setListStatus()` with `loading` / `empty` / `error` kinds; `retry` button; `textContent` only | IT department (no employees); app stopped | Pass — empty message and "Cannot reach the server…" both render; no `innerHTML` in the source |
| R7 | Three related domain tables exist in MySQL with enforced relationships | `model/Employee.java`, `model/SalaryChange.java`; `docs/week13/schema.sql` | `SHOW CREATE TABLE`; FK-constrained delete attempt | Pass — FKs on `employee.department_id` and `salary_changes.employee_id`; deleting a referenced department is refused |
| R8 | Frontend is served over HTTP from the same origin as the API, with the base URL as a setting | `static/index.html`, `static/js/config.js` (`window.API_BASE = ""`) | Load `http://localhost:8080/`, check no CORS preflight in Network | Pass — no `OPTIONS` request, no `Access-Control-*` headers |
| R9 | The database is the Week 8 schema, and the Week 8 normalization is completed | `docs/week13/schema.sql` — `employee` extended, FK added, `salary_changes` created | `SHOW CREATE TABLE employee`; compare with the original `(id, department_id)` table | Pass — 8 columns + FK + status `CHECK` |
| R10 | A join-based SQL view exists on the MySQL schema | `docs/week13/view.sql` — `v_employee_salary` joins all three tables | `SELECT … FROM v_employee_salary`; `WHERE drift <> 0` | Pass — 15 rows, `MAX(ABS(drift)) = 0.00` |
| R11 | Seed rows are normalized from the Week 8 source, not invented | `docs/week13/seed.sql` — `INSERT … SELECT … JOIN department` from `employee_week8_backup` | Compare `employee` rows with the backup; `SUM(salary)` vs ledger | Pass — 15 employees, 20 ledger rows, payroll 1,131,000.00 |

API contract preserved: the Postman collection was rewritten for the new domain
and ran green at this checkpoint (23 requests, 55 assertions, 0 failures).
Week 14 grew the same collection to 28 requests / 73 assertions; the branch
number in `docs/week14/checkpoint.md` is the current one.

---

## 2. Setup and run

### Prerequisites

- JDK 26, MySQL 9.7 running on `127.0.0.1:3307`
- Maven wrapper is included — no local Maven install needed
- The Week 8 database `infoman1_week8` with `employee_week8_backup`

### 1. Build the schema (once)

`schema.sql` recreates the three application tables. It leaves
`employee_week8_backup` untouched.

```powershell
$mysql = "C:\Program Files\MySQL\MySQL Server 9.7\bin\mysql.exe"
Get-Content -Raw docs\week13\schema.sql | & $mysql -h 127.0.0.1 -P 3307 -u root -p infoman1_week8
```

`mysql -e "source file.sql"` fails in this client; piping the file with
`Get-Content -Raw` works. An interactive `source docs/week13/schema.sql` also
works.

### 2. Configure credentials

Credentials are read from environment variables; nothing secret is committed.
See `application.properties.example` for the shape.

```powershell
$env:DB_URL      = "jdbc:mysql://127.0.0.1:3307/infoman1_week8?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER     = "root"
$env:DB_PASSWORD = "<your-password>"
```

### 3. Load the demo data and the view

```powershell
Get-Content -Raw docs\week13\seed.sql | & $mysql -h 127.0.0.1 -P 3307 -u root -p infoman1_week8
Get-Content -Raw docs\week13\view.sql | & $mysql -h 127.0.0.1 -P 3307 -u root -p infoman1_week8
```

Expected: 7 departments, 15 employees, 20 salary changes.

### 4. Start the application

```powershell
.\mvnw.cmd spring-boot:run
```

`ddl-auto=none`: Hibernate validates nothing and creates nothing — the schema
comes from `schema.sql`. That is deliberate, so the database cannot drift from
the submitted DDL.

### 5. Open the interface

<http://localhost:8080/>

### 6. Run the API contract tests

The collection assumes an **empty** employee table, because it creates fixed
codes and deletes fixed ids. Empty it first, then restore the demo data:

```powershell
Get-Content -Raw docs\week13\reset.sql | & $mysql -h 127.0.0.1 -P 3307 -u root -p infoman1_week8
npx --yes newman run docs/employee-directory.postman_collection.json --env-var baseUrl=http://localhost:8080
Get-Content -Raw docs\week13\seed.sql | & $mysql -h 127.0.0.1 -P 3307 -u root -p infoman1_week8
```

Expected: 28 requests, 73 assertions, 0 failures (23 / 55 at this
checkpoint; week 14 added the salary ledger and delete-guard cases).

---

## 3. Versions actually used

| Component | Version |
| --- | --- |
| JDK | 26.0.1 |
| Spring Boot | 4.1.1 |
| Spring Framework / Spring Data JPA | managed by Spring Boot 4.1.1 |
| Hibernate ORM | 7.4.5.Final |
| MySQL Server | 9.7.2 |
| MySQL Connector/J | 9.7.0 |
| H2 | 2.4.240 — `test` scope only |
| Maven Wrapper | 3.9.9 |
| Newman (via `npx`) | 6.2.3 |
| Browser used for evidence | Chrome, 1920×1080 |

---

## 4. Database schema

All three tables live in `infoman1_week8`, beside the untouched
`employee_week8_backup`.

```sql
CREATE TABLE `department` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_department_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE `employee` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `emp_code` char(5) NOT NULL,
  `first_name` varchar(50) NOT NULL,
  `last_name` varchar(50) NOT NULL,
  `job_title` varchar(40) NOT NULL,
  `salary` decimal(10,2) NOT NULL,
  `hire_date` date NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'ACTIVE',
  `department_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_employee_emp_code` (`emp_code`),
  KEY `idx_employee_department` (`department_id`),
  CONSTRAINT `fk_employee_department`
    FOREIGN KEY (`department_id`) REFERENCES `department` (`id`),
  CONSTRAINT `chk_employee_status`
    CHECK (`status` IN ('ACTIVE', 'ON_LEAVE', 'INACTIVE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE `salary_changes` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `amount_change` decimal(10,2) NOT NULL,
  `reason` varchar(20) NOT NULL,
  `changed_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_salary_changes_employee` (`employee_id`),
  CONSTRAINT `fk_salary_changes_employee`
    FOREIGN KEY (`employee_id`) REFERENCES `employee` (`id`),
  CONSTRAINT `chk_salary_changes_reason`
    CHECK (`reason` IN ('HIRE', 'RAISE', 'BONUS', 'DEDUCTION', 'ADJUSTMENT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

Constraints that carry meaning:

- `department.name` unique — no duplicate departments.
- `employee.emp_code` unique — no duplicate employee codes.
- `employee.department_id` NOT NULL + FK — an employee always belongs to a real
  department. The Week 8 `employee` table had neither the column value nor the
  FK; this is the normalization being completed.
- `employee.status` `CHECK` — the API enum and the database agree on the three
  allowed values.
- `salary_changes.employee_id` NOT NULL + FK — a ledger row always references a
  real employee, which is why an employee with history cannot be deleted by hand
  without handling the ledger first.

### The join-based view

```sql
CREATE OR REPLACE VIEW v_employee_salary AS
SELECT d.name                                   AS department,
       e.id                                     AS employee_id,
       CONCAT(e.first_name, ' ', e.last_name)   AS employee,
       e.job_title                              AS job_title,
       e.status                                 AS status,
       e.salary                                 AS current_salary,
       COUNT(s.id)                              AS change_count,
       COALESCE(SUM(s.amount_change), 0)        AS ledger_total,
       ROUND(e.salary - COALESCE(SUM(s.amount_change), 0), 2) AS drift
FROM employee e
JOIN department d     ON d.id = e.department_id
LEFT JOIN salary_changes s ON s.employee_id = e.id
GROUP BY e.id, d.name, e.first_name, e.last_name, e.job_title, e.status, e.salary;
```

`drift` is the integrity check: `employee.salary` minus the sum of that
employee's ledger rows. It is `0.00` for every row when the cached salary and
the ledger agree.

```sql
SELECT MAX(ABS(drift)) FROM v_employee_salary;   -- 0.00
SELECT * FROM v_employee_salary WHERE drift <> 0; -- no rows
```

---

## 5. Test log — actual vs expected

| Test | Expected | Actual | Status |
| --- | --- | --- | --- |
| `GET /api/employees?page=0&size=5` | `content` length 5, `totalElements` 15, `totalPages` 3 | 5 / 15 / 3 | Pass |
| `GET /api/employees?page=1&size=5` | 5 rows, `first:false`, `last:false` | 5 / false / false | Pass |
| `GET /api/employees?page=2&size=5` | 5 rows, `first:false`, `last:true` | 5 / false / true | Pass |
| `GET /api/employees?departmentId=1` | `200` with `content: []`, `totalPages: 0` (IT has no seed rows) | 200, empty array | Pass |
| `GET /api/employees?departmentId=6` | 3 rows, all in Support | 3 | Pass |
| `GET /api/employees/9999` | `404` + `ErrorResponse` message | `{"status":404,"message":"Employee not found with id: 9999",...}` | Pass |
| `GET /api/employees/abc` | `400` invalid parameter value | `{"status":400,"message":"Invalid value 'abc' for parameter 'id'",...}` | Pass |
| `GET /api/employees?sort=nope,asc` | `400` invalid sort field | `{"status":400,"message":"Invalid sort field 'nope'",...}` | Pass |
| `GET /api/employees?size=500` | page size capped at 100 | `pageable.pageSize` 100 | Pass |
| `GET /api/departments` | raw array of 7 departments | 7 objects | Pass |
| `/` and `/css`, `/js` assets | all `200` from port 8080 | 200 / 200 / 200 / 200 / 200 | Pass |
| Browser row vs API JSON | identical values | Mario Gutierrez, E2951, Sales, 107500.00, ACTIVE | Pass |
| API JSON vs SQL for id 1 | identical values | Mario Gutierrez, Sales, 107500.00, drift 0.00 | Pass |
| Pager at both ends | Next disabled on last page, Previous on first | as expected | Pass |
| Empty filter (IT) | empty state, pager "Page 0 of 0" | as expected | Pass |
| Server stopped, Retry clicked | connection-failure message, Retry visible | "Cannot reach the server. Is the Spring Boot app running?" | Pass |
| Postman collection on empty employee table | 73 assertions, 0 failures | 73 / 0 (55 at this checkpoint) | Pass |
| Postman collection on seeded data | — | fixed codes and ids collide with seed rows | Expected, documented — use `reset.sql` first |
| Data survives an application restart | rows still present | 15 employees, 20 ledger rows after restart | Pass |
| Ledger integrity | every employee's `drift` is 0 | `MAX(ABS(drift)) = 0.00` | Pass |

---

## 6. Evidence

All screenshots are in `docs/week13/evidence/`.

| File | Content |
| --- | --- |
| `01-list.png` | Employee list, "Showing 5 of 15 employees.", Page 1 of 3, Previous disabled |
| `02-detail.png` | Detail panel for Mario Gutierrez (id 1) loaded from the API |
| `03-network.png` | DevTools → Network → `Fetch/XHR` → `/api/employees?page=0&size=5` → **Response**, showing the `content` array |
| `04-sql-crosscheck.png` | Employee id 1 in three places: browser detail (`$107,500.00`), `GET /api/employees/1` JSON (`107500.00`), and the `SELECT … FROM v_employee_salary` row (`107500.00`, `drift 0.00`), with `git branch` showing `week13` |
| `05-empty.png` | IT department filter, "No employees match this department.", Page 0 of 0 |
| `06-not-found.png` | "No employee exists with ID 9999." from a real `404` |

`04-sql-crosscheck.png` uses the same id in all three panes, so the number on
screen can be traced back to the stored row.

---

## 7. Known defects and limitations

| # | Item | Impact | Plan |
| --- | --- | --- | --- |
| D1 | Postman collection fails against seeded data (409 on fixed codes, 400/404 on fixed ids) | Contract test is not runnable without a reset | Documented; `docs/week13/reset.sql` added. Making the collection seed-independent is a week 16 test task |
| D2 | `salary_changes` has no HTTP surface | Third table is not reachable through the API yet | Week 14 — atomic salary-change endpoint |
| D3 | Employee delete is not yet blocked when ledger rows exist | A manual `DELETE` on an employee with history fails at the DB level with a 500-class error rather than a clean 409 | Week 14, together with D2 |
| D4 | Pager has no "jump to page" and no page-size control | Cosmetic; not required by the milestone | Not planned |
| D5 | Salaries are formatted as USD in the UI | Display-only; values are correct | Not planned |
| D6 | `ddl-auto=none` requires `schema.sql` before first start | A fresh clone cannot start against an empty schema | Week 17 release configuration (migrations or a documented bootstrap step) |
| D7 | Week 8 leftovers (`pet`, `student`, `course`, `enrollment`, `user`, `app_user`, `user_profile`) still exist in `infoman1_week8` | None — separate tables, not touched by this app | Leave untouched |
| D8 | INFOMAN1 `week13/` folder not created yet | Dual-course deliverable incomplete | Copy `schema.sql`, `seed.sql`, `view.sql` from `docs/week13/` |

---

## 8. INFOMAN1 link (dual-enrolled)

This branch is the shared application for both courses. The INFOMAN1 deliverables
are the three SQL files in `docs/week13/`:

| File | Purpose |
| --- | --- |
| `docs/week13/schema.sql` | The three tables and constraints from section 4 |
| `docs/week13/seed.sql` | Seed rows normalized from `employee_week8_backup` |
| `docs/week13/view.sql` | The join-based view `v_employee_salary` |

The INFOMAN1 repository folder is not created yet; when it is, it will live at
`infoman1/week13/` in the INFOMAN1 repository and link back to
<https://github.com/arcticWulf123/webdev2/tree/week13>.

---

## 9. Change log

| Commit | Change |
| --- | --- |
| `chore: switch datasource to MySQL` | `mysql-connector-j` added, H2 moved to test scope, datasource pointed at the Week 8 database via env placeholders, `application.properties.example` added |
| `feat: complete Week 8 normalization and add salary ledger` | `Department`, `Employee`, `EmploymentStatus`, `SalaryChange`, `SalaryChangeReason`, `docs/week13/schema.sql`, `seed.sql`, `view.sql`, `reset.sql` |
| `feat: vanilla JS employee directory` | `static/index.html`, `css/styles.css`, `js/config.js`, `js/api.js`, `js/app.js` |
| `test: rewrite Postman collection for the HR domain` | `docs/employee-directory.postman_collection.json` — 23 requests, 55 assertions at this checkpoint (28 / 73 after week 14) |
| `docs: week13 lecture, checkpoint and evidence` | `docs/week13/lecture.md`, this checkpoint, six evidence screenshots |

Verified after every stage with `.\mvnw.cmd clean package` and a live browser
check; no stage left the application unable to start.

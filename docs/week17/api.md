# Week 17 API reference

This is the API contract of the released application. It is unchanged from
Week 16 except for the new public `/health` endpoint and the clearer `409`
answer for a database refusal.

All request and response bodies are JSON. The browser and the API are served
from the same origin, so no CORS configuration is needed.

---

## 1. Authentication and CSRF

| Method | Path | Auth | Body | Success |
| --- | --- | --- | --- | --- |
| `GET` | `/api/auth/csrf` | public | - | `200` `{ "headerName": "X-CSRF-TOKEN", "token": "..." }` |
| `POST` | `/api/auth/login` | public + CSRF | `{ "username": "...", "password": "..." }` | `200` `{ "username": "manager", "role": "MANAGER" }` |
| `GET` | `/api/auth/me` | signed in | - | `200` `{ "username": "...", "role": "..." }` |
| `POST` | `/api/auth/logout` | signed in + CSRF | - | `204` |

The session cookie is `JSESSIONID` (`HttpOnly`, `SameSite=Lax`, `Secure` only
when `SESSION_COOKIE_SECURE=true`).

Every mutating request must send the token from `GET /api/auth/csrf` in the
header named by `headerName`. The frontend does this for every `POST`, `PUT` and
`DELETE`.

Roles:

- `READER` may read employees, departments and salary history.
- `MANAGER` may also create, update and delete employees/departments and post
  salary changes.

Wrong role or a missing/rotated CSRF token returns `403`. A missing or expired
session returns `401`.

---

## 2. Health

| Method | Path | Auth | Success | Failure |
| --- | --- | --- | --- | --- |
| `GET` | `/health` | public | `200` `{ "status": "UP", "database": "UP" }` | `503` `{ "status": "DOWN", "database": "DOWN" }` |

The endpoint runs `SELECT 1` on the application's own connection. It exposes no
version, host, account or SQL detail. It is a release smoke check, not a full
diagnostic.

---

## 3. Employees

| Method | Path | Role | Body | Success |
| --- | --- | --- | --- | --- |
| `GET` | `/api/employees` | any signed-in | - | `200` Spring `Page` of employees |
| `GET` | `/api/employees/{id}` | any signed-in | - | `200` employee |
| `POST` | `/api/employees` | `MANAGER` | `EmployeeRequestDTO` | `201` + `Location` |
| `PUT` | `/api/employees/{id}` | `MANAGER` | `EmployeeUpdateDTO` | `200` employee |
| `DELETE` | `/api/employees/{id}` | `MANAGER` | - | `204` |

### List parameters

| Parameter | Default | Notes |
| --- | --- | --- |
| `page` | `0` | 0-based; a negative value is clamped to `0` |
| `size` | `20` | capped at the controller maximum |
| `sort` | `id` | `field,asc` or `field,desc`; unknown field returns `400` |
| `departmentId` | none | filters to one department |

Example:

```http
GET /api/employees?page=0&size=5&sort=lastName,asc&departmentId=1
```

### Request fields

`POST /api/employees` (`EmployeeRequestDTO`):

| Field | Rule |
| --- | --- |
| `empCode` | required, 3-5 characters, unique |
| `firstName`, `lastName` | required, max 50 |
| `jobTitle` | required, max 40 |
| `salary` | required, greater than 0, max 8 integer digits and 2 decimals |
| `hireDate` | required, today or earlier |
| `status` | `ACTIVE`, `ON_LEAVE` or `INACTIVE` |
| `departmentId` | required, must exist |

`PUT /api/employees/{id}` (`EmployeeUpdateDTO`) uses the same fields **without
`salary`**. Money only moves through the salary ledger.

### Response shape

```json
{
  "id": 9,
  "empCode": "W17A",
  "firstName": "Release",
  "lastName": "Candidate",
  "fullName": "Release Candidate",
  "jobTitle": "Verifier",
  "salary": 4321.00,
  "hireDate": "2024-02-29",
  "status": "ACTIVE",
  "departmentId": 1,
  "departmentName": "Engineering"
}
```

Creating an employee also writes the opening `HIRE` salary row in the same
transaction. Deleting an employee removes that opening row; an employee with
post-hire history is refused with `409`.

---

## 4. Salary history

| Method | Path | Role | Body | Success |
| --- | --- | --- | --- | --- |
| `GET` | `/api/employees/{id}/salary-changes` | any signed-in | - | `200` array, newest first |
| `POST` | `/api/employees/{id}/salary-changes` | `MANAGER` | `{ "amountChange": 100.00, "reason": "RAISE" }` | `201` + `Location` |

`amountChange` is non-zero and may be negative (a deduction), but the resulting
salary may not go below zero. `reason` is one of `RAISE`, `BONUS`, `DEDUCTION`,
`ADJUSTMENT`; `HIRE` is written only by employee creation.

The update of `employee.salary` and the insert into `salary_changes` happen in
one transaction. If the insert is refused, the salary update is rolled back too.

Response:

```json
{
  "id": 12,
  "employeeId": 9,
  "amountChange": 50.00,
  "reason": "RAISE",
  "changedAt": "2026-12-09T12:35:39Z",
  "currentSalary": 4471.00
}
```

---

## 5. Departments

| Method | Path | Role | Body | Success |
| --- | --- | --- | --- | --- |
| `GET` | `/api/departments` | any signed-in | - | `200` array |
| `GET` | `/api/departments/{id}` | any signed-in | - | `200` department |
| `POST` | `/api/departments` | `MANAGER` | `{ "name": "Quality" }` | `201` + `Location` |
| `PUT` | `/api/departments/{id}` | `MANAGER` | `{ "name": "Quality" }` | `200` department |
| `DELETE` | `/api/departments/{id}` | `MANAGER` | - | `204` |

A department name is required and unique. Deleting a department that still has
employees returns `409`.

Response:

```json
{ "id": 7, "name": "Quality" }
```

---

## 6. Errors

All errors use the same body:

```json
{
  "status": 409,
  "message": "The database rejected this change; nothing was saved. Reference 6bf764e6-...",
  "errors": null,
  "timestamp": "2026-12-09T12:35:40.357792500Z"
}
```

| Status | Meaning |
| --- | --- |
| `400` | validation failed; `errors[]` names the field and message |
| `401` | not signed in, or the session expired |
| `403` | wrong role, or missing/invalid CSRF token |
| `404` | resource id not found |
| `409` | duplicate, delete guard (history/employees), or a database refusal |
| `500` | unexpected server fault |

A validation error example:

```json
{
  "status": 400,
  "message": "Validation failed",
  "errors": [
    { "field": "empCode", "message": "empCode must be 3 to 5 characters" },
    { "field": "hireDate", "message": "hireDate cannot be in the future" }
  ],
  "timestamp": "..."
}
```

### The database-refusal `409`

Week 16 found that a MySQL `SIGNAL` (and a deadlock or lock timeout) is a
`DataAccessException` but not a `DataIntegrityViolationException`, so it fell
through to an opaque `500`. Week 17 adds a specific handler:

- the transaction still rolls back;
- the client receives `409` with "nothing was saved" and a reference id;
- the SQLSTATE and cause go to the server log only.

This is why the forced-rollback UAT now sees `409`, not `500`.

---

## 7. Contract notes

- `PUT` is a full replacement of the editable fields.
- `salary` is intentionally not editable by `PUT`; use the ledger endpoint.
- Pagination returns a Spring `Page`: `content`, `totalElements`, `totalPages`,
  `number`, `size`.
- The report view `v_employee_salary` is not exposed over HTTP. It is read only
  by the report account and is used for database/reporting UAT.
- `/health` is the only anonymous non-auth endpoint added in Week 17.

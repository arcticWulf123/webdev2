# Week 17 setup - reproducible release

This folder installs the Week 17 release from the files in `release/`. The
release revision is **`wk17-1`** and the database objects match the INFOMAN1
`week17/release/` bundle exactly.

The setup is deliberately explicit: a fresh empty database is created first,
then reviewed SQL installs the objects, then two restricted accounts are
created, then the application starts. Nothing resets a database by accident.

---

## 1. Prerequisites

| Item | Value used for the rehearsal |
| --- | --- |
| JDK | 26.0.1 (the project targets Java 25) |
| Spring Boot | 4.1.1 |
| MySQL Server | 9.7.2 at `127.0.0.1:3307` |
| MySQL client | `mysql.exe` and `mysqldump.exe` from MySQL 9.7 |
| Shell | Windows PowerShell 5.1 |
| Browser (UAT) | Chrome, driven by `playwright-core` outside the repo |
| Release database | `infoman1_week17_source` (disposable) |
| Restore target | `infoman1_week17_restore` (disposable) |

`infoman1_week8` is the Week 8 development database. This setup never points at
it and never changes it.

---

## 2. Environment variables

Only non-secret names are committed. Passwords live in an untracked local file
such as `%TEMP%\opencode\week17-secrets.ps1`.

| Variable | Used by | Purpose |
| --- | --- | --- |
| `MYSQL_ROOT_PASSWORD` | setup only | creates the disposable database and accounts |
| `WK17_RUNTIME_PASSWORD` | app | password for `wk17_runtime` |
| `WK17_REPORT_PASSWORD` | reports | password for `wk17_report` |
| `WK17_BACKUP_PASSWORD` | backup rehearsal | password for `wk17_backup` |
| `WK17_RESTORE_PASSWORD` | restore rehearsal | password for `wk17_restore` |
| `WK17_READER_PASSWORD` | user provisioning | local test login `reader` |
| `WK17_MANAGER_PASSWORD` | user provisioning | local test login `manager` |

Load them in the current PowerShell window:

```powershell
. "$env:TEMP\opencode\week17-secrets.ps1"   # local only; never committed
. "$env:TEMP\opencode\week16-secrets.ps1"   # provides MYSQL_ROOT_PASSWORD
```

No password, BCrypt hash or session id is written to the repository.

---

## 3. Build the application

```powershell
cd C:\Users\User\webdev2
.\mvnw.cmd -B -DskipTests package
```

The packaged jar is `target\taskmanager-0.0.1-SNAPSHOT.jar`. If port 8084 is
still held by an earlier run, stop it before packaging:

```powershell
Get-NetTCPConnection -LocalPort 8084 -State Listen | Stop-Process -Force
```

---

## 4. Install the release database

```powershell
.\docs\week17\release_setup.ps1
```

The script:

1. refuses to run unless the database name is exactly
   `infoman1_week17_source`;
2. drops and recreates **only that disposable database**;
3. applies `release/schema.sql`, the migration, `release/seed.sql` and
   `release/views.sql` in the documented order;
4. substitutes the placeholders in `release/access_control.sql` and creates
   `wk17_runtime` and `wk17_report`;
5. asserts the expected counts before it finishes.

Expected output:

```text
departments  employees  ledger_rows  payroll
6            8          11           50900.00
view_rows    view_salary  ledger_total  drift
8            50900.00     50900.00      0.00
```

If a number differs, the script throws instead of leaving a half-installed
release.

### Why the order matters

| Step | File | Reason |
| --- | --- | --- |
| 1 | `schema.sql` | creates tables and constraints; no rows |
| 2 | `migrations/001_...` | adds the composite history index once; no-op on re-run |
| 3 | `seed.sql` | inserts the fictional rows; only `INSERT`, no reset |
| 4 | `views.sql` | creates `v_employee_salary` from versioned code, not a dump |
| 5 | `access_control.sql` | grants the runtime/report identities |

The full rationale is in `release/execution_order.md`.

---

## 5. Create the application logins

`seed.sql` leaves `auth_user` empty on purpose. The one-off `provision` profile
writes BCrypt hashes:

```powershell
.\docs\week17\provision_users.ps1
```

Re-running updates `reader` and `manager`; it never duplicates them. The
runtime account can read `auth_user` but cannot create or promote a user.

---

## 6. Start the application

```powershell
$env:DB_URL      = "jdbc:mysql://127.0.0.1:3307/infoman1_week17_source?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER     = "wk17_runtime"
$env:DB_PASSWORD = $env:WK17_RUNTIME_PASSWORD
$env:SESSION_COOKIE_SECURE = "false"    # local HTTP; true behind HTTPS

java -jar target\taskmanager-0.0.1-SNAPSHOT.jar --server.port=8083
```

Open <http://127.0.0.1:8083/> and sign in as `manager` or `reader` with the
locally provisioned passwords.

The app never runs as `root` and never creates or alters objects:
`spring.jpa.hibernate.ddl-auto=none` in the shipped profile.

---

## 7. Smoke test

```powershell
Invoke-RestMethod http://127.0.0.1:8083/health
```

Expected:

```json
{"status":"UP","database":"UP"}
```

`/health` is public but says only whether the process and its required database
answer. It is not a substitute for the UAT: `SELECT 1` proves the connection,
not that every workflow is correct.

Then check the release rows through the restricted account:

```powershell
$mysql = "C:\Program Files\MySQL\MySQL Server 9.7\bin\mysql.exe"
$env:MYSQL_PWD = $env:WK17_RUNTIME_PASSWORD
& $mysql -h 127.0.0.1 -P 3307 -u wk17_runtime --table infoman1_week17_source `
  -e "SELECT COUNT(*) AS employees FROM employee;"
Remove-Item Env:\MYSQL_PWD
```

Expected `8` before the UAT creates its marker employee.

---

## 8. Rebuilding and safety rails

- `release_setup.ps1` may rebuild `infoman1_week17_source` because it is the
  named disposable rehearsal database. It refuses every other name.
- The routine application start does **not** run the setup script and does
  **not** truncate or drop anything.
- `seed.sql` contains no `TRUNCATE`, `DELETE` or `DROP`. Re-running it on a
  database that already has the rows fails on the fixed primary keys instead of
  wiping data.
- The real `infoman1_week8` database is never referenced by these scripts.

For a clean local re-run:

```powershell
.\docs\week17\release_setup.ps1
.\docs\week17\provision_users.ps1
```

---

## 9. Backup and restore rehearsal

Run the whole rehearsal in one command:

```powershell
.\docs\week17\backup_restore_rehearsal.ps1
```

It creates `infoman1_week17_restore`, dumps the source tables as
`wk17_backup`, strips `DEFINER`/`CREATE DATABASE`/`USE`/`DROP TABLE` from the
dump, restores as `wk17_restore`, installs the view from `views.sql`, and
re-provisions the target accounts (`wk17_restore_runtime`,
`wk17_restore_report`).

The observed transcript is summarised in the INFOMAN1 repository
(`week17/restore_report.md`) and stored in `evidence/backup/`.

Two MySQL 9 details worth knowing:

- `mysqldump` dumps column-masking policies by default and the backup account
  cannot read them, so the rehearsal passes `--skip-masking-policies`.
- Without `--skip-add-locks`, the dump contains `LOCK TABLES`, which the
  restore account does not need. `--skip-add-locks` keeps the restore to
  `CREATE`/`INSERT`/`ALTER`.

The restore target gets its own account names. Reusing `wk17_runtime` would
revoke the source grants because the template begins with `REVOKE ALL`.

---

## 10. After a successful run

Point the app at the restore target and repeat a workflow:

```powershell
$env:DB_URL  = "jdbc:mysql://127.0.0.1:3307/infoman1_week17_restore?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER = "wk17_restore_runtime"
$env:DB_PASSWORD = $env:WK17_RUNTIME_PASSWORD
java -jar target\taskmanager-0.0.1-SNAPSHOT.jar --server.port=8084
```

Observed in the rehearsal: 9 employees, 13 ledger rows and payroll
`55,321.00` immediately after restore; after a `+50 RAISE` and one
create/delete round trip, 9 employees, 14 ledger rows, payroll `55,371.00`,
`drift = 0.00`.

Full evidence: `docs/week17/evidence/` and
`infoman1/week17/evidence/restore_app_workflow.txt`.

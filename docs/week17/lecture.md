# Week 17 lecture - turning a working project into a release

Weeks 13-16 built an application that works. Week 17 asks a different question:

> Could somebody else install this, run it, break it, restore it, and get the
> same result without asking me?

That is what "release" means here. It is not a zip file and a screenshot. It is
a small set of versioned files plus commands that reproduce the result.

The two courses share one schema revision, **`wk17-1`**, and the same object
names. WEBDEV2 supplies the application; INFOMAN1 supplies the database
release and the restore proof.

```
release/            reviewed SQL: schema, seed, view, migration, grants
docs/week17/        setup, API, user guide, UAT, this lecture, checkpoint
evidence/           what actually happened when it was run
```

---

## 1. "It runs on my machine" is not reproducible

A release has to answer four separate questions:

1. **What objects exist?** Tables, columns, constraints, indexes, the view.
2. **What data is safe to ship?** Fictional seed, no real names or payroll.
3. **Who may connect?** A runtime account with only the privileges it needs.
4. **How do we know it still works?** UAT that was executed and recorded.

Week 13's `schema.sql` already described the tables, but its seed depended on a
Week 8 backup table. That is fine for a one-off exercise and wrong for a
release: a new machine does not have `employee_week8_backup`. Week 17 replaces
it with `release/seed.sql`, which is self-contained and entirely fictional.

The release seed is also designed so every number can be checked by hand:

```
departments 6 | employees 8 | ledger rows 11 | payroll 50,900.00
view rows 8   | drift 0.00
```

If a clean install does not produce exactly those numbers, the install is
wrong. That is a much stronger statement than "the page loaded".

---

## 2. Install order is part of the design

`release/execution_order.md` fixes this order:

```powershell
mysql ... $db < release/schema.sql
mysql ... $db < release/migrations/001_add_salary_changes_employee_changed.sql
mysql ... $db < release/seed.sql
mysql ... $db < release/views.sql
mysql ... $db < release/access_control.sql   # local substituted copy
```

Why not one big file?

- `schema.sql` is the base contract. Running it twice must fail loudly, not
  silently overwrite a database.
- The migration is additive and idempotent. It can be applied to a Week 16
  database or to a fresh install; it checks `information_schema` first.
- `seed.sql` contains only `INSERT`. There is no `TRUNCATE`, `DELETE` or
  `DROP`, so a wrong target cannot be wiped by accident.
- `views.sql` installs the report view from versioned code. This is important
  for restore: the view is code, not data.
- Grants come last, after the objects they reference exist.

That last point solves a portability trap. A `mysqldump` of a view can contain
`DEFINER=`source_user`@`localhost``. Restoring it on another machine fails if
that account does not exist. The release avoids the trap by not dumping the
view at all; `views.sql` is applied by the maintainer, and the resulting
`DEFINER` is the maintainer's own account.

---

## 3. Least privilege is a release feature

The runtime account is not root. The release template gives it only:

```sql
GRANT SELECT, INSERT, UPDATE, DELETE ON <DB>.department    TO '<RUNTIME_USER>'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON <DB>.employee      TO '<RUNTIME_USER>'@'localhost';
GRANT SELECT, INSERT, DELETE         ON <DB>.salary_changes TO '<RUNTIME_USER>'@'localhost';
GRANT SELECT                         ON <DB>.auth_user      TO '<RUNTIME_USER>'@'localhost';
```

Notice two deliberate gaps:

- **No `UPDATE` on `salary_changes`.** The ledger is append-only. A correction
  is a new row, not a rewrite of history.
- **No `CREATE`, `ALTER`, `DROP` or `INDEX`.** The schema is installed from
  reviewed SQL, never by Hibernate at startup.

The report account is even narrower: `SELECT` on `v_employee_salary` only.
It cannot read the base tables. That is why `SHOW GRANTS` is part of the
evidence and why the UAT tries the denied actions instead of assuming they
fail.

A subtle release bug found during this week: the first restore rehearsal
reused `wk17_runtime` on the target. The grant template starts with `REVOKE ALL
PRIVILEGES` on that account, so provisioning the target silently removed the
source privileges. The fix is to give each installed database its own account
pair:

```
source  -> wk17_runtime        / wk17_report
restore -> wk17_restore_runtime / wk17_restore_report
```

This is a good example of a problem that only appears when two environments are
real at the same time.

---

## 4. A health check is not the same as a test

Week 17 adds a public `GET /health`:

```java
@GetMapping
public ResponseEntity<HealthResponse> health() {
    try {
        jdbc.queryForObject("SELECT 1", Integer.class);
        return ResponseEntity.ok(new HealthResponse("UP", "UP"));
    } catch (DataAccessException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new HealthResponse("DOWN", "DOWN"));
    }
}
```

It answers one question: can this process reach its required database right
now? It deliberately exposes only `status` and `database`.

`SELECT 1` does **not** prove that `employee` has the right columns, that the
ledger is consistent, or that a role is enforced. Those need UAT. The health
check is a fast smoke signal during deployment, not a replacement for the
scenario matrix.

It is also not Spring Boot Actuator. Actuator is useful, but its default
endpoint set is wider than a course release needs; one read-only endpoint is
easier to reason about.

---

## 5. Backup, sanitize, restore - in that order

The rehearsal uses three separate identities:

| Identity | Purpose | Privileges |
| --- | --- | --- |
| `wk17_backup` | read the synthetic source | `SELECT`, `SHOW VIEW`, `TRIGGER`, `LOCK TABLES` |
| `wk17_restore` | write the empty target | `CREATE`, `INSERT`, `ALTER`, `INDEX`, `REFERENCES`, `SELECT` |
| maintainer | install the view and grants | runs reviewed SQL only |

The dump command is intentionally narrow:

```powershell
mysqldump -h 127.0.0.1 -P 3307 -u wk17_backup `
  --single-transaction --no-tablespaces --skip-add-drop-table --skip-add-locks `
  --skip-masking-policies --set-gtid-purged=OFF --no-create-db --skip-comments `
  infoman1_week17_source department employee salary_changes auth_user > backup.sql
```

Each flag has a job:

- `--single-transaction` takes a consistent InnoDB snapshot without locking the
  source for the whole export.
- `--no-create-db` removes `CREATE DATABASE`; the dump cannot create or select
  a database by itself.
- `--skip-add-drop-table` removes `DROP TABLE`; it can only create into an
  empty target.
- `--skip-add-locks` removes `LOCK TABLES`, which the restore account does not
  need.
- `--skip-masking-policies` avoids MySQL 9's attempt to read a global policy
  table that the backup account is not allowed to see.
- `--set-gtid-purged=OFF` avoids GTID statements that do not apply to this
  local server.

After the dump, the rehearsal strips any `DEFINER=` line and asserts that no
`CREATE DATABASE`, `USE` or `DROP TABLE` survived. A dump is not trusted just
because `mysqldump` produced it.

Restore goes into a **new empty** `infoman1_week17_restore`. The source is never
overwritten or dropped. The view is installed from `views.sql`, and the target
accounts are re-provisioned from the sanitized template, because a dump does
not contain MySQL accounts or grants.

Verification checks more than row counts:

- counts and selected business rows (`E1001`, `W17A`);
- `v_employee_salary` totals and `drift = 0.00`;
- the constraints still reject a duplicate code, an invalid status and a bad
  foreign key;
- the runtime account still cannot rewrite the ledger or create a table;
- the report account still cannot read a base table;
- the packaged app connects to the target and completes a real workflow.

The last point matters. A restore that only counts rows can still be unusable;
the application has to work against it.

---

## 6. UAT has to be executed, not described

The browser suite in `browser/acceptance.js` runs the real page against the
real Spring Boot app and the real MySQL database. It covers:

1. anonymous `401` + real login;
2. authorized create / read / update / salary change / delete;
3. reader UI hiding **and** a direct `403`;
4. pagination, filter and empty report state;
5. a forced database failure after the first write, with rollback;
6. logout and restart persistence.

The forced failure uses a trigger, not a mock:

```sql
IF NEW.amount_change = 999999.99 THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'week17 UAT forced failure ...';
END IF;
```

The employee insert runs first, then the ledger insert fails, then Spring rolls
the transaction back. The UAT checks both answers:

- the database has no partial employee or ledger row;
- the client receives `409` with "nothing was saved" and a reference id.

Before Week 17 the same failure produced an opaque `500`. The cause is that a
MySQL `SIGNAL` is a `DataAccessException` but not a
`DataIntegrityViolationException`. The new handler catches the wider family and
logs the SQLSTATE for support without returning SQL text to the browser.

The restart check is equally important: after stopping and restarting the
process, `W17A` is still there with salary `4,421.00`. That proves the data is
in MySQL, not in a Java map.

---

## 7. What to carry forward

- A release is **files + commands + evidence**, not a running process on one
  laptop.
- Make the destructive path explicit and name-guarded. Never "just drop it".
- Prefer reviewed SQL over ORM auto-DDL for a release schema.
- Give each environment its own restricted accounts.
- Do not dump what you can re-install from versioned code (the view).
- Strip and assert on dump contents; do not trust the tool blindly.
- Test the restore with the application, not only with `COUNT(*)`.
- Record who ran the UAT, when, and what the actual output was.

The Week 17 release passes because all of those statements are true at the same
time, and the evidence in `evidence/` shows it.

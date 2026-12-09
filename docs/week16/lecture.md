# Week 16 lecture — F4: testing a real application

Week 15 made the app secure. Week 16 makes the claim checkable: 22 automated
tests and 15 browser checks, all passing, none skipped. This lecture explains
what each layer of the suite is allowed to prove, so you can tell a test that
catches a bug from a test that only looks busy.

---

## 1. "Tested" means four different questions

A single test cannot answer all of these, so the suite has four layers:

| Question | Best answered by | This project |
| --- | --- | --- |
| Does the business rule make the right decision? | unit test with mocks | `EmployeeServiceTest` (8 tests) |
| Does the HTTP + security contract hold? | API test through the real filter chain | `EmployeeApiSecurityTest` (12 tests) |
| Does the database actually commit or roll back? | integration test on the real DB | `EmployeeTransactionMySqlTest` (2 tests) |
| Can a person complete the task in a browser? | end-to-end test | `browser/acceptance.js` (15 checks, 11 scenarios) |

The important word is **boundary**. Each layer is designed to cross exactly one
boundary and stop there. A mock test that also asserts database constraints is
repeating work badly; a browser test that also checks a 409 message for every
edge case is slow and flaky. Put the assertion at the cheapest layer that can
really observe it.

---

## 2. Layer 1 — business rules with mocks

`src/test/java/com/midterm/service/EmployeeServiceTest.java`

All three repositories are Mockito mocks. That isolates the *decisions*:

- creating an employee writes two rows (employee, then the opening `HIRE` entry)
  with the same salary;
- a missing department aborts before any write;
- a hand-posted `HIRE` row, a zero amount, and a deduction below zero are all
  refused, and the in-memory salary is left alone;
- delete is refused when the ledger has any non-`HIRE` row;
- an allowed delete removes the ledger row **before** the employee row.

Two techniques worth copying:

```java
// Capture what was actually passed, instead of trusting a return value.
ArgumentCaptor<SalaryChange> ledger = ArgumentCaptor.forClass(SalaryChange.class);
verify(salaryChangeRepository).save(ledger.capture());
assertThat(ledger.getValue().getReason()).isEqualTo(SalaryChangeReason.HIRE);

// Order matters for the foreign key. InOrder fails if these swap.
InOrder order = inOrder(salaryChangeRepository, employeeRepository);
order.verify(salaryChangeRepository).deleteByEmployeeId(1L);
order.verify(employeeRepository).delete(employee);
```

`verify(repository, never()).save(...)` is what proves a refusal *changed
nothing* — an exception alone only proves the code complained.

What this layer cannot prove: that the two writes share a transaction, that SQL
constraints exist, or that MySQL rolls anything back. That is layer 3's job.

---

## 3. Layer 2 — API and security through the real filters

`src/test/java/com/midterm/api/EmployeeApiSecurityTest.java`

`@SpringBootTest` + `@AutoConfigureMockMvc` starts the real application context.
The filter chain, method security, CSRF, JSON 401/403 handlers and the exception
advice are all real. Nothing calls `SecurityMockMvcConfigurers.springSecurity()`
with filters disabled, because the filters *are* the subject.

The 12 tests cover the five required categories:

| Category | Tests |
| --- | --- |
| anonymous denial | `anonymousCannotReadEmployees`, `anonymousMutationGets401NotCsrf403` |
| role denial | `readerCannotCreateDepartmentWithValidCsrf` |
| authorized success | `readerCanReadEmployeeList`, `managerCanCreateDepartmentWithValidCsrf`, `loginReturns200...` |
| validation failure | `managerGetsValidationErrorsForBadEmployee` |
| missing / conflicting resource | `readerGets404ForMissingEmployee`, `duplicateEmployeeCodeReturns409` |
| CSRF contract | `managerWithoutCsrfGets403CsrfMessage`, `anonymousMutationGets401NotCsrf403` |
| input edge cases | `unknownSortFieldReturns400`, `negativePageIsClampedToFirstPage` |

Three lessons that cost real debugging time:

**1. `@WithMockUser` did not work here.** With Spring Security 7, every request
came back `401`. The reason: `SecurityContextHolderFilter` reloads the context
from the session, wiping the test's value. Attaching the authentication to the
*request* is the reliable hook:

```java
mockMvc.perform(get("/api/employees").with(user("reader").roles("READER")))
```

**2. The CSRF post-processor is not a security bypass.** `.with(csrf())` supplies
a valid token so the test can reach the role check. The matching negative test
calls the same endpoint *without* it and expects the CSRF message. Both together
prove the token is actually checked.

**3. Assert the database, not just the status.** After a denied write the test
checks `departments.findAll()` is still size 1. A `403` with a committed row
would be a worse bug than a `200`.

H2 is used for this layer (`application-test.properties`). That is a deliberate
trade: these tests are about HTTP and security state, not SQL dialect. The schema
rules are proved on MySQL in layer 3.

---

## 4. Layer 3 — the real transaction boundary

`src/test/java/com/midterm/integration/EmployeeTransactionMySqlTest.java`

This class runs against the disposable MySQL database
`webdev2_week16_test`, not H2. Two details make it a real test:

**It is NOT annotated `@Transactional`.** A test-level transaction would be
rolled back by the test framework, so a broken `@Transactional` in the service
would still look fine. Here the service commits or rolls back at its own
boundary, and the test then looks at the result.

**It reads back through a separate connection.** `JdbcTemplate` borrows another
pooled connection, so the assertions see committed state, not the service's
first-level cache. That is the difference between "the entity is in the
persistence context" and "the row is in the table".

### Commit case

Create an employee with salary `4321.00`, then verify on the other connection:

- one `employee` row with code `MYSQ1`;
- one `HIRE` ledger row for `4321.00`;
- drift `0.00`, where drift is `employee.salary − SUM(amount_change)`.

### Rollback case, forcing a failure *after* the first write

A test that fails before any insert proves nothing about rollback. The test DB
therefore installs a trigger (`docs/week16/rollback_trigger.sql`) that rejects
one magic ledger amount:

```sql
CREATE TRIGGER trg_week16_fail_hire
BEFORE INSERT ON salary_changes
FOR EACH ROW
BEGIN
  DECLARE visible_rows INT;
  DECLARE failure_message VARCHAR(255);
  IF NEW.amount_change = 999999.99 THEN
    SELECT COUNT(*) INTO visible_rows FROM employee WHERE salary = 999999.99;
    SET failure_message = CONCAT(
      'week16 forced failure after employee insert; employee_rows=', visible_rows);
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
  END IF;
END
```

`Employee` uses an IDENTITY id, so the employee `INSERT` happens before the
ledger `INSERT`. The count inside the trigger is `1`, which is the proof the
failure came *after* the first write. The test asserts that number from the
exception message, then checks on a second connection that **both** tables kept
nothing:

```java
assertThat(messages).contains("employee_rows=1");
assertThat(employeeRows).isZero();
assertThat(orphanLedgerRows).isZero();
```

That `employee_rows=1` is also in the surefire report
(`evidence/rollback-trigger-message.txt`), so the claim is not just prose.

### The safety rail

The test asserts, before doing anything, that it is connected to the right
database and account:

```java
assertThat(database).isEqualTo("webdev2_week16_test");
assertThat(account).startsWith("webdev2_test@");
```

A destructive test without that guard is a live-database incident waiting to
happen. The setup script has the same rule: it refuses to run unless the name is
exactly `webdev2_week16_test`.

---

## 5. Layer 4 — the browser

`docs/week16/browser/acceptance.js`

Only a browser can prove that a real click produces the expected screen: the
pager, the empty filter state, field errors, the delete confirmation, the
manager-only controls, and the expired-session redirect.

Two rules keep it from being flaky:

**Wait for state, not time.** `await page.waitForSelector("#app-view:not([hidden])")`
or a `waitForFunction` on the text. `sleep(1000)` passes on a fast laptop and
fails in CI.

**Wait for the list, not only the status.** The page sets
"Employee … created with ID 9." *before* it refetches the list. The first version
of this suite asserted the row immediately and failed against perfectly good
code. The fix is a helper that waits for the row itself — a useful reminder that
a failing test is sometimes wrong about *when*, not *what*.

Screenshots and `results.json` are committed as evidence; the runner's log is
`evidence/browser/run.log`.

---

## 6. The disposable database and least privilege

`docs/week16/test_db_setup.ps1` builds a database that can be destroyed:

- **name check** — refuses anything except `webdev2_week16_test`;
- **two accounts** — `webdev2_test@localhost` (app: DML on the three domain
  tables, `SELECT` on `auth_user`) and `webdev2_report@localhost` (`SELECT` on
  the report view only);
- **ordering** — database → objects → grants, because MySQL refuses a grant on a
  table that does not exist yet;
- **smoke checks** — seed counts, view drift `0`, trigger present, and three
  expected denials (runtime view read, runtime `CREATE TABLE`, report base-table
  read).

The seed (`test_seed.sql`) is fictional and hand-checkable: eight employees,
eleven ledger rows, three with post-hire history, Marketing empty, two UI pages
of five. Every expected number in the matrix can be verified by counting.

---

## 7. Two defects this process found

### D16 — SQL logging on in the shipped profile

`application.properties` had `spring.jpa.show-sql=true`, so production printed
every statement, including table and column names. SQL logging is a debugging
tool, not a default: it is noise, it costs I/O, and its output goes wherever the
logs go.

Fix: the shipped file says `false`; `application-dev.properties` turns it on.
Verified live: 0 `Hibernate:` lines in the default profile, 8 in `dev` after one
list request.

### D17 — an expired session looked like a permission problem

CSRF is checked **before** authentication. A signed-out user clicking Save sent
a stale token, failed CSRF first, and received
`403 Missing or invalid CSRF token`. The page only redirects on `401`, so the
user was stranded with a misleading error.

Fix: the denial handler inspects the authentication. Anonymous + CSRF failure is
`401 Authentication required`; a signed-in user with a wrong token is still
`403`. The regression test and browser case 12 prove the sign-in form now
appears.

Both defects are documented with before/after evidence in `defects.md`.

---

## 8. A non-defect is also a result

The suite started with a hypothesis that `?page=-1` caused a `500`. Testing
showed Spring's pageable resolver clamps a negative page to `0`, treats
`size <= 0` as "use the default", and an unknown `sort` property already returns
`400 Invalid sort field 'notacolumn'`. Tests now pin that behaviour instead of
"fixing" working code. A good test report says what was ruled out, not only what
was fixed.

---

## 9. Counting scenarios honestly

| Layer | Tests | Notes |
| --- | --- | --- |
| service | 8 | 8 methods, all mocked, 0 skips |
| API/security | 12 | 12 methods through the real filters, 0 skips |
| MySQL integration | 2 | commit + rollback, 0 skips |
| browser | 15 | 15 assertions grouped into 11 named scenarios |
| **total** | **37** | no `@Disabled`, no filters, no skips |

Requirement was 3 / 5 / 2 / 8. The extra tests are the edge cases the defect
investigation produced, not padding: every one of them failed at least once
while the bug existed.

---

## 10. Commands

```powershell
# Unit + API tests (H2, no database needed)
.\mvnw.cmd -B test

# All three JUnit layers. MySQL tests need the test DB and its secrets.
. "$env:TEMP\opencode\week16-secrets.ps1"   # local only, never committed
.\mvnw.cmd -B test

# Browser suite (app running on 8082 against the test DB)
$env:NODE_PATH = "$env:TEMP\opencode\w15-browser\node_modules"
node docs\week16\browser\acceptance.js
```

`test_report.md` has the exact setup sequence, including re-provisioning the two
test users after a database reset.

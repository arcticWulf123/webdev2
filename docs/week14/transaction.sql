-- INFOMAN1 — week 14: the same two-table workflow, at SQL level.
--
-- The application runs these statements inside one Spring transaction
-- (EmployeeService.applySalaryChange). This script does the same by hand so
-- the rollback can be inspected in a plain mysql client.
--
-- Run it connected to infoman1_week8:
--   Get-Content -Raw docs\week14\transaction.sql | & $mysql -h 127.0.0.1 -P 3307 -u root -p infoman1_week8
--
-- It ends with ROLLBACK, so the demo rows are left exactly as they were.

START TRANSACTION;

-- 1. Read the cached total and the ledger sum.
SELECT e.id,
       e.first_name,
       e.last_name,
       e.salary                          AS cached_salary,
       COALESCE(SUM(s.amount_change), 0) AS ledger_total
FROM employee e
LEFT JOIN salary_changes s ON s.employee_id = e.id
WHERE e.id = 5
GROUP BY e.id, e.first_name, e.last_name, e.salary;

-- 2. Write 1: move the cached salary.
UPDATE employee
   SET salary = salary + 1000.00
 WHERE id = 5;

-- 3. Write 2: append the audit row that explains the move.
INSERT INTO salary_changes (employee_id, amount_change, reason, changed_at)
VALUES (5, 1000.00, 'RAISE', NOW(6));

-- 4. Both writes are visible inside the transaction, and still consistent.
SELECT e.id,
       e.salary                          AS cached_salary,
       COALESCE(SUM(s.amount_change), 0) AS ledger_total,
       ROUND(e.salary - COALESCE(SUM(s.amount_change), 0), 2) AS drift
FROM employee e
LEFT JOIN salary_changes s ON s.employee_id = e.id
WHERE e.id = 5
GROUP BY e.id, e.salary;

-- 5. Simulate the failure the application guards against.
ROLLBACK;

-- 6. After the rollback: the salary and the ledger are back to their old
--    values, and no orphan ledger row exists.
SELECT e.id,
       e.salary                          AS cached_salary,
       COALESCE(SUM(s.amount_change), 0) AS ledger_total,
       ROUND(e.salary - COALESCE(SUM(s.amount_change), 0), 2) AS drift
FROM employee e
LEFT JOIN salary_changes s ON s.employee_id = e.id
WHERE e.id = 5
GROUP BY e.id, e.salary;

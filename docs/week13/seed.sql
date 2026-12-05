-- Week 13 seed data for the HR / payroll domain (schema: infoman1_week8).
--
-- Run after schema.sql. This script RESETS the two data tables and rebuilds
-- them from `employee_week8_backup`, so it can be re-run safely and always
-- produces the same rows.
--
-- Employees are taken as the three longest-serving (lowest emp_id) people in
-- each department that appears in the Week 8 backup: Sales, Engineering,
-- Support, Finance and HR. IT and Marketing have no employees in that source,
-- so they stay empty — which is also the empty-state test case.
--
-- Every employee's salary equals the sum of their salary_changes rows.

SET FOREIGN_KEY_CHECKS = 0;
TRUNCATE TABLE salary_changes;
TRUNCATE TABLE employee;
SET FOREIGN_KEY_CHECKS = 1;

-- Normalize the flat Week 8 table: department text -> department.id
INSERT INTO employee (emp_code, first_name, last_name, job_title, salary, hire_date, status, department_id)
SELECT emp_code, first_name, last_name, job_title, salary, hire_date,
       UPPER(REPLACE(status, ' ', '_')) AS status,
       department_id
FROM (
  SELECT b.emp_code, b.first_name, b.last_name, b.job_title, b.salary, b.hire_date,
         b.status, d.id AS department_id,
         ROW_NUMBER() OVER (PARTITION BY b.department ORDER BY b.emp_id) AS rn
  FROM employee_week8_backup b
  JOIN department d ON d.name = b.department
) ranked
WHERE rn <= 3
ORDER BY department_id, emp_code;

-- Opening ledger entry: the hire salary.
INSERT INTO salary_changes (employee_id, amount_change, reason, changed_at)
SELECT id, salary, 'HIRE', TIMESTAMP(hire_date, '09:00:00')
FROM employee;

-- Three raises, applied to the ledger and the cached salary together.
INSERT INTO salary_changes (employee_id, amount_change, reason, changed_at)
SELECT id, 5000.00, 'RAISE', '2026-11-15 10:00:00.000000'
FROM employee ORDER BY salary DESC LIMIT 3;

UPDATE employee e
JOIN (SELECT id FROM employee ORDER BY salary DESC LIMIT 3) t ON t.id = e.id
SET e.salary = e.salary + 5000.00;

-- Two bonuses, same pattern.
INSERT INTO salary_changes (employee_id, amount_change, reason, changed_at)
SELECT id, 2500.00, 'BONUS', '2026-11-20 09:30:00.000000'
FROM employee ORDER BY salary ASC LIMIT 2;

UPDATE employee e
JOIN (SELECT id FROM employee ORDER BY salary ASC LIMIT 2) t ON t.id = e.id
SET e.salary = e.salary + 2500.00;

-- Week 13 join-based view (INFOMAN1 deliverable).
-- Schema: infoman1_week8
--
-- Joins the three domain tables and exposes an integrity check: `drift` is
-- employee.salary minus the sum of that employee's ledger rows. It is 0.00 for
-- every row when the cached salary and the ledger agree.
--
-- Run after seed.sql.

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

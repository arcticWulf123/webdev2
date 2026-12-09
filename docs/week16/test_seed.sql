-- Week 16 fictional seed data for the disposable test database.
-- Database: webdev2_week16_test (never the development database)
--
-- This is NOT a copy of the Week 8 data. It is a small, hand-designed set so
-- every expected count and sum in the test matrix can be checked by hand.
--
-- Invariants kept on purpose:
--   * employee.salary = SUM(salary_changes.amount_change) for every employee
--   * five employees have only their opening HIRE row (deletable)
--   * three employees have post-hire history (delete is refused with 409)
--   * Marketing has no employees (empty state in the UI)
--   * eight employees span two pages of the UI's five-row page size
--
-- Re-runnable: it truncates only the three domain tables.

SET FOREIGN_KEY_CHECKS = 0;
TRUNCATE TABLE salary_changes;
TRUNCATE TABLE employee;
TRUNCATE TABLE department;
SET FOREIGN_KEY_CHECKS = 1;

INSERT INTO department (id, name) VALUES
  (1, 'Engineering'),
  (2, 'Finance'),
  (3, 'HR'),
  (4, 'IT'),
  (5, 'Marketing'),
  (6, 'Sales');

-- salary = sum of that employee's ledger rows below.
INSERT INTO employee
  (id, emp_code, first_name, last_name, job_title, salary, hire_date, status, department_id)
VALUES
  (1, 'E1001', 'Ada',         'Lovelace',  'Programmer',       7500.00, '2020-01-15', 'ACTIVE',   1),
  (2, 'E1002', 'Grace',       'Hopper',    'Systems Analyst',  6800.00, '2019-03-01', 'ACTIVE',   1),
  (3, 'E1003', 'Alan',        'Turing',    'Researcher',       7500.00, '2018-06-20', 'ON_LEAVE', 1),
  (4, 'F2001', 'Katherine',   'Johnson',   'Accountant',       5400.00, '2021-02-10', 'ACTIVE',   2),
  (5, 'H3001', 'Mary',        'Jackson',   'Recruiter',        4800.00, '2022-05-05', 'ACTIVE',   3),
  (6, 'I4001', 'Tim',         'Berners-Lee','Web Developer',   6500.00, '2017-09-01', 'ACTIVE',   4),
  (7, 'S6001', 'Margaret',    'Hamilton',  'Account Manager',  5900.00, '2020-11-11', 'ACTIVE',   6),
  (8, 'S6002', 'Barbara',     'Liskov',    'Sales Lead',       6500.00, '2019-07-07', 'INACTIVE', 6);

-- Opening HIRE row for every employee.
INSERT INTO salary_changes (employee_id, amount_change, reason, changed_at) VALUES
  (1, 7000.00, 'HIRE', '2020-01-15 09:00:00.000000'),
  (2, 6800.00, 'HIRE', '2019-03-01 09:00:00.000000'),
  (3, 7200.00, 'HIRE', '2018-06-20 09:00:00.000000'),
  (4, 5400.00, 'HIRE', '2021-02-10 09:00:00.000000'),
  (5, 4800.00, 'HIRE', '2022-05-05 09:00:00.000000'),
  (6, 6100.00, 'HIRE', '2017-09-01 09:00:00.000000'),
  (7, 5900.00, 'HIRE', '2020-11-11 09:00:00.000000'),
  (8, 6500.00, 'HIRE', '2019-07-07 09:00:00.000000');

-- Post-hire history: these three employees must survive a delete attempt.
INSERT INTO salary_changes (employee_id, amount_change, reason, changed_at) VALUES
  (1,  500.00, 'RAISE', '2021-01-15 09:00:00.000000'),
  (3,  300.00, 'BONUS', '2019-06-20 09:00:00.000000'),
  (6,  400.00, 'RAISE', '2018-09-01 09:00:00.000000');

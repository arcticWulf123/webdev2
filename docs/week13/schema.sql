-- Week 13 schema — HR / payroll domain in the Week 8 database.
-- Schema: infoman1_week8
--
-- Run order:
--   1. schema.sql   (this file)
--   2. seed.sql
--   3. view.sql
--
-- This rebuilds the three application tables. `employee_week8_backup` is left
-- untouched: it is the denormalized Week 8 source the seed normalizes from.
-- Rebuilding is intentional so the script is reproducible on a fresh copy of
-- the Week 8 database.

SET FOREIGN_KEY_CHECKS = 0;
DROP VIEW IF EXISTS v_employee_salary;
DROP TABLE IF EXISTS salary_changes;
DROP TABLE IF EXISTS employee;
DROP TABLE IF EXISTS department;
SET FOREIGN_KEY_CHECKS = 1;

-- 1. Departments — the Week 8 rows, kept as-is, with the constraint the
--    original table was missing.
CREATE TABLE department (
  id   BIGINT       NOT NULL AUTO_INCREMENT,
  name VARCHAR(255) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_department_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO department (id, name) VALUES
  (1, 'IT'),
  (2, 'Sales'),
  (3, 'HR'),
  (4, 'Finance'),
  (5, 'Marketing'),
  (6, 'Support'),
  (7, 'Engineering');

-- 2. Employees — the Week 8 normalization completed. The original `employee`
--    table had only (id, department_id) and no foreign key.
CREATE TABLE employee (
  id            BIGINT        NOT NULL AUTO_INCREMENT,
  emp_code      CHAR(5)       NOT NULL,
  first_name    VARCHAR(50)   NOT NULL,
  last_name     VARCHAR(50)   NOT NULL,
  job_title     VARCHAR(40)   NOT NULL,
  salary        DECIMAL(10,2) NOT NULL,
  hire_date     DATE          NOT NULL,
  status        VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE',
  department_id BIGINT        NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_employee_emp_code (emp_code),
  KEY idx_employee_department (department_id),
  CONSTRAINT fk_employee_department
    FOREIGN KEY (department_id) REFERENCES department (id),
  CONSTRAINT chk_employee_status
    CHECK (status IN ('ACTIVE', 'ON_LEAVE', 'INACTIVE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3. Salary changes — the append-only ledger. `employee.salary` is the cached
--    current value; the sum of this table explains it.
CREATE TABLE salary_changes (
  id            BIGINT        NOT NULL AUTO_INCREMENT,
  employee_id   BIGINT        NOT NULL,
  amount_change DECIMAL(10,2) NOT NULL,
  reason        VARCHAR(20)   NOT NULL,
  changed_at    DATETIME(6)   NOT NULL,
  PRIMARY KEY (id),
  KEY idx_salary_changes_employee (employee_id),
  CONSTRAINT fk_salary_changes_employee
    FOREIGN KEY (employee_id) REFERENCES employee (id),
  CONSTRAINT chk_salary_changes_reason
    CHECK (reason IN ('HIRE', 'RAISE', 'BONUS', 'DEDUCTION', 'ADJUSTMENT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

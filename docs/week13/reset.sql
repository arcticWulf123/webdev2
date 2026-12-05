-- Empties the two data tables and any department created by a test run.
--
-- Use this before running the Postman/Newman collection: the collection
-- assumes no employees and creates its own department. Run docs/week13/seed.sql
-- afterwards to restore the demo rows.
--
-- The seven Week 8 departments are kept: they are reference data.

SET FOREIGN_KEY_CHECKS = 0;
TRUNCATE TABLE salary_changes;
TRUNCATE TABLE employee;
DELETE FROM department
 WHERE name NOT IN ('IT', 'Sales', 'HR', 'Finance', 'Marketing', 'Support', 'Engineering');
SET FOREIGN_KEY_CHECKS = 1;

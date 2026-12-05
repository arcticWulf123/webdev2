-- Empties the two data tables without inserting anything.
--
-- Use this before running the Postman/Newman collection: the collection
-- assumes no employees and no extra departments. Run docs/week13/seed.sql
-- afterwards to restore the demo rows.
--
-- Departments are kept: the seven Week 8 departments are reference data.

SET FOREIGN_KEY_CHECKS = 0;
TRUNCATE TABLE salary_changes;
TRUNCATE TABLE employee;
SET FOREIGN_KEY_CHECKS = 1;

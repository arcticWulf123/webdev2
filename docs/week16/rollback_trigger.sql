-- Week 16 test-only trigger used to prove transaction rollback on MySQL.
-- Database: webdev2_week16_test (applied by docs/week16/test_db_setup.ps1)
--
-- WHY A TRIGGER
--   The rollback test needs a failure AFTER the employee insert has already
--   reached MySQL but BEFORE the transaction commits. Mocking the repository
--   would never cross the real transaction boundary, so the database itself
--   rejects the ledger insert for one marker salary.
--
--   `employee` uses IDENTITY generation, so `employeeRepository.save()` runs
--   the INSERT immediately to obtain the generated id. The ledger insert comes
--   second and this trigger fails it. Spring then rolls the whole transaction
--   back, which must also remove the employee row.
--
-- The marker is deliberately unusual (999999.99) so no seed row and no normal
-- UI action can hit it by accident.

DROP TRIGGER IF EXISTS trg_week16_fail_hire;

DELIMITER $$
CREATE TRIGGER trg_week16_fail_hire
BEFORE INSERT ON salary_changes
FOR EACH ROW
BEGIN
  DECLARE visible_rows INT;
  DECLARE failure_message VARCHAR(255);

  IF NEW.amount_change = 999999.99 THEN
    -- Read the row the service inserted in this same transaction. A value of
    -- 1 proves the failure happened AFTER the first write, not before it.
    SELECT COUNT(*) INTO visible_rows
      FROM employee
     WHERE salary = 999999.99;

    -- SIGNAL needs a variable or literal here, not an arbitrary expression.
    SET failure_message = CONCAT(
      'week16 forced failure after employee insert; employee_rows=',
      visible_rows);

    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = failure_message;
  END IF;
END$$
DELIMITER ;

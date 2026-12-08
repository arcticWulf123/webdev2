-- INFOMAN1 / WEBDEV2 Week 15 - application users for authentication
-- Database: infoman1_week8 (same database as the Week 13 schema)
--
-- WHO RUNS THIS: the maintainer (root), never the runtime account.
-- The runtime account receives SELECT on this table only, because the
-- application reads users during login but never creates or edits them.
--
-- Passwords are NOT inserted here. Rows are created by the one-off
-- provisioning profile (see checkpoint.md), which hashes the password
-- with BCrypt and writes only the hash. This file is safe to commit.
--
-- Execution order: after week13/schema.sql (the three domain tables).
--
-- Why auth_user and not app_user: Week 8 already left a different app_user
-- table in infoman1_week8. Reusing that name would either fail or, worse,
-- depend on leftover columns. This table is new and untouched by older weeks.

CREATE TABLE IF NOT EXISTS infoman1_week8.auth_user (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  username      VARCHAR(50)  NOT NULL,
  password_hash VARCHAR(68)  NOT NULL,
  role          VARCHAR(20)  NOT NULL,
  enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
  created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_auth_user_username (username),
  CONSTRAINT chk_auth_user_role CHECK (role IN ('READER', 'MANAGER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- The application may look a user up; it may not create one.
-- Adjust the database name if this is applied to a differently named copy.
GRANT SELECT ON infoman1_week8.auth_user TO 'hr_app'@'localhost';

-- Read-only reporting account does not need this table at all.
-- Verify the result:
--   SHOW GRANTS FOR 'hr_app'@'localhost';
--   SELECT username, role, LEFT(password_hash, 4) AS hash_prefix FROM auth_user;

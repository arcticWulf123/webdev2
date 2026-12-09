package com.midterm.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.midterm.dto.EmployeeRequestDTO;
import com.midterm.dto.EmployeeResponseDTO;
import com.midterm.service.EmployeeService;

/**
 * Real MySQL transaction tests.
 *
 * Deliberately NOT annotated @Transactional: the service must commit or roll
 * back at its own transaction boundary. Rows are read back through JdbcTemplate,
 * which borrows a separate pooled connection, so the assertions see committed
 * state rather than the service's persistence context.
 *
 * The failed-write case relies on trg_week16_fail_hire, installed by
 * docs/week16/test_db_setup.ps1. The trigger fires on the ledger insert and
 * reports how many employee rows are already visible in that transaction.
 */
@SpringBootTest
@ActiveProfiles("mysql-test")
class EmployeeTransactionMySqlTest {

    private static final String COMMIT_CODE = "MYSQ1";
    private static final String ROLLBACK_CODE = "FAIL1";
    private static final BigDecimal FORCED_FAILURE_SALARY = new BigDecimal("999999.99");

    @Autowired
    private EmployeeService employeeService;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void verifyTargetDatabaseAndCleanMarkers() {
        String database = jdbc.queryForObject("SELECT DATABASE()", String.class);
        String account = jdbc.queryForObject("SELECT CURRENT_USER()", String.class);

        // A write test must never run against infoman1_week8 by accident.
        assertThat(database).isEqualTo("webdev2_week16_test");
        assertThat(account).startsWith("webdev2_test@");

        deleteMarkerRows();
    }

    @AfterEach
    void cleanUp() {
        deleteMarkerRows();
    }

    @Test
    @DisplayName("create commits the employee and its opening HIRE row together")
    void createCommitsEmployeeAndHireRow() {
        EmployeeResponseDTO created = employeeService.create(request(COMMIT_CODE, "4321.00"));

        assertThat(created.id()).isNotNull();

        // Separate connection: these rows must already be committed.
        Integer employeeRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM employee WHERE emp_code = ?",
                Integer.class, COMMIT_CODE);
        Integer hireRows = jdbc.queryForObject("""
                SELECT COUNT(*)
                  FROM salary_changes sc
                  JOIN employee e ON e.id = sc.employee_id
                 WHERE e.emp_code = ?
                   AND sc.reason = 'HIRE'
                   AND sc.amount_change = 4321.00
                """, Integer.class, COMMIT_CODE);
        BigDecimal drift = jdbc.queryForObject("""
                SELECT e.salary - COALESCE(SUM(sc.amount_change), 0)
                  FROM employee e
                  LEFT JOIN salary_changes sc ON sc.employee_id = e.id
                 WHERE e.emp_code = ?
                 GROUP BY e.id, e.salary
                """, BigDecimal.class, COMMIT_CODE);

        assertThat(employeeRows).isEqualTo(1);
        assertThat(hireRows).isEqualTo(1);
        assertThat(drift).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("create rolls back the employee when the ledger insert fails after it")
    void createRollsBackAfterFirstWrite() {
        Throwable thrown = assertThrows(RuntimeException.class,
                () -> employeeService.create(request(ROLLBACK_CODE, FORCED_FAILURE_SALARY.toPlainString())));

        String messages = messages(thrown);
        // employee_rows=1 is produced inside the trigger: the employee insert
        // had already executed when the ledger insert was rejected.
        assertThat(messages).contains("week16 forced failure after employee insert");
        assertThat(messages).contains("employee_rows=1");

        // Independent connection after rollback: neither table kept a row.
        Integer employeeRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM employee WHERE emp_code = ?",
                Integer.class, ROLLBACK_CODE);
        Integer orphanLedgerRows = jdbc.queryForObject("""
                SELECT COUNT(*)
                  FROM salary_changes sc
                  JOIN employee e ON e.id = sc.employee_id
                 WHERE e.emp_code = ?
                """, Integer.class, ROLLBACK_CODE);
        Integer salaryRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM employee WHERE salary = ?",
                Integer.class, FORCED_FAILURE_SALARY);

        assertThat(employeeRows).isZero();
        assertThat(orphanLedgerRows).isZero();
        assertThat(salaryRows).isZero();
    }

    /* ---------- helpers ---------- */

    private static EmployeeRequestDTO request(String empCode, String salary) {
        return new EmployeeRequestDTO(
                empCode,
                "Transaction",
                "Test",
                "Verifier",
                new BigDecimal(salary),
                LocalDate.of(2024, 1, 1),
                null,
                1L);
    }

    private void deleteMarkerRows() {
        jdbc.update("""
                DELETE sc FROM salary_changes sc
                JOIN employee e ON e.id = sc.employee_id
                WHERE e.emp_code IN (?, ?)
                """, COMMIT_CODE, ROLLBACK_CODE);
        jdbc.update("DELETE FROM employee WHERE emp_code IN (?, ?)",
                COMMIT_CODE, ROLLBACK_CODE);
    }

    private static String messages(Throwable thrown) {
        StringBuilder builder = new StringBuilder();
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            if (current.getMessage() != null) {
                builder.append(current.getMessage()).append(" | ");
            }
        }
        return builder.toString();
    }
}

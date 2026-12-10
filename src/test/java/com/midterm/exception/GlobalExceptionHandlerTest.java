package com.midterm.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.UncategorizedSQLException;

import com.midterm.dto.ErrorResponse;

/**
 * The Week 16 cross-layer finding (D19): a user-defined MySQL SIGNAL is a
 * DataAccessException but not a DataIntegrityViolationException. The handler
 * must still answer with a safe conflict and a reference, never the SQL text.
 */
class GlobalExceptionHandlerTest {

    @Test
    @DisplayName("a non-integrity database refusal becomes a safe 409 with a reference")
    void dataAccessRefusalIsAConflictWithReference() {
        SQLException cause = new SQLException(
                "week16 forced failure after employee insert; employee_rows=1", "45000");
        UncategorizedSQLException failure = new UncategorizedSQLException(
                "insert salary change", "INSERT INTO salary_changes ...", cause);

        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        ResponseEntity<ErrorResponse> response = handler.handleDataAccess(failure);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        ErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getMessage())
                .contains("nothing was saved")
                .contains("Reference")
                .doesNotContain("salary_changes")
                .doesNotContain("45000")
                .doesNotContain("employee_rows");
    }
}

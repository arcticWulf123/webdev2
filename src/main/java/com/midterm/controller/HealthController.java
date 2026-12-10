package com.midterm.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.midterm.dto.HealthResponse;

/**
 * Release smoke check. It answers one question: can this process reach its
 * required database right now?
 *
 * <p>This is deliberately not Spring Boot Actuator. Actuator is useful, but its
 * default endpoint set is broader than a release needs; a single public
 * read-only endpoint is easier to reason about and cannot expose internals.
 *
 * <p>`SELECT 1` proves the connection and credentials, not that every table is
 * correct. That distinction is why the release UAT still exercises real
 * database-backed workflows.
 */
@RestController
@RequestMapping("/health")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final JdbcTemplate jdbc;

    public HealthController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public ResponseEntity<HealthResponse> health() {
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return ResponseEntity.ok(new HealthResponse("UP", "UP"));
        } catch (DataAccessException ex) {
            // Log the cause for operators; return only the safe status word.
            log.warn("Health check could not reach the database: {}",
                    ex.getMostSpecificCause().getMessage());
            return ResponseEntity
                    .status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new HealthResponse("DOWN", "DOWN"));
        }
    }
}

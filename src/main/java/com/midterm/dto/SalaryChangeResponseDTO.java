package com.midterm.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.midterm.model.SalaryChangeReason;

/**
 * One ledger entry plus the employee's salary as it stands when the response
 * is built. For the list endpoint that is the current salary, not a salary
 * recorded at that row's date.
 */
public record SalaryChangeResponseDTO(
        Long id,
        Long employeeId,
        BigDecimal amountChange,
        SalaryChangeReason reason,
        Instant changedAt,
        BigDecimal currentSalary) {
}

package com.midterm.dto;

import java.math.BigDecimal;

import com.midterm.model.SalaryChangeReason;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/**
 * A single entry in the salary ledger. Negative amounts are valid (a
 * deduction); zero is rejected by the service because it records nothing.
 */
public record SalaryChangeRequestDTO(
        @NotNull(message = "amountChange is required")
        @Digits(integer = 8, fraction = 2, message = "amountChange must have at most 8 digits and 2 decimals")
        BigDecimal amountChange,

        @NotNull(message = "reason is required")
        SalaryChangeReason reason) {
}

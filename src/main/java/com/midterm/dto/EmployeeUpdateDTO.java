package com.midterm.dto;

import java.time.LocalDate;

import com.midterm.model.EmploymentStatus;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

/**
 * Update body. Salary is deliberately absent: money only moves through
 * POST /api/employees/{id}/salary-changes, which writes the ledger row too.
 */
public record EmployeeUpdateDTO(
        @NotBlank(message = "empCode is required")
        @Size(min = 3, max = 5, message = "empCode must be 3 to 5 characters")
        String empCode,

        @NotBlank(message = "firstName is required")
        @Size(max = 50, message = "firstName must be at most 50 characters")
        String firstName,

        @NotBlank(message = "lastName is required")
        @Size(max = 50, message = "lastName must be at most 50 characters")
        String lastName,

        @NotBlank(message = "jobTitle is required")
        @Size(max = 40, message = "jobTitle must be at most 40 characters")
        String jobTitle,

        @NotNull(message = "hireDate is required")
        @PastOrPresent(message = "hireDate cannot be in the future")
        LocalDate hireDate,

        EmploymentStatus status,

        @NotNull(message = "departmentId is required")
        Long departmentId) {
}

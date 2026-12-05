package com.midterm.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.midterm.model.EmploymentStatus;

public record EmployeeResponseDTO(
        Long id,
        String empCode,
        String firstName,
        String lastName,
        String fullName,
        String jobTitle,
        BigDecimal salary,
        LocalDate hireDate,
        EmploymentStatus status,
        Long departmentId,
        String departmentName) {
}

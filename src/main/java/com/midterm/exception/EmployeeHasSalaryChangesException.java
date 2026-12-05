package com.midterm.exception;

public class EmployeeHasSalaryChangesException extends RuntimeException {

    public EmployeeHasSalaryChangesException(String message) {
        super(message);
    }
}

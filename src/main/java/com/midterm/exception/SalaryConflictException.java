package com.midterm.exception;

/**
 * The requested change would leave the employee with a negative salary, or the
 * change is not applicable to the employee's current state. 409 Conflict: the
 * request is well formed, but the resource is not in a state that accepts it.
 */
public class SalaryConflictException extends RuntimeException {

    public SalaryConflictException(String message) {
        super(message);
    }
}

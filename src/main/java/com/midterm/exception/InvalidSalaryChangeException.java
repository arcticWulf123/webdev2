package com.midterm.exception;

/**
 * The change is malformed for business reasons (zero amount, or a HIRE entry
 * posted by hand). 400: the payload itself is invalid.
 */
public class InvalidSalaryChangeException extends RuntimeException {

    public InvalidSalaryChangeException(String message) {
        super(message);
    }
}

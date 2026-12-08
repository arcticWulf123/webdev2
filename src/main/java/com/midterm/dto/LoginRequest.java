package com.midterm.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * What the login form sends. Only a username and a password: a client cannot
 * choose its own role, because the role is read from app_user after the
 * credentials are verified.
 */
public record LoginRequest(
        @NotBlank(message = "username is required") String username,
        @NotBlank(message = "password is required") String password) {
}

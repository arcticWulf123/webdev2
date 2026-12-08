package com.midterm.dto;

/**
 * The CSRF header name and token the frontend must echo on state-changing
 * requests. The token lives in the server session; this DTO is only the
 * hand-off so JavaScript can put it in a header.
 */
public record CsrfResponse(String headerName, String token) {
}

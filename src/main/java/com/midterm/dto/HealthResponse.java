package com.midterm.dto;

/**
 * The public health check body. It deliberately exposes only two words: whether
 * the process is up and whether its required database dependency answered. No
 * version, host, account or SQL detail leaks to an anonymous caller.
 */
public record HealthResponse(String status, String database) {
}

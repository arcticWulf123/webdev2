package com.midterm.dto;

/**
 * Safe description of the signed-in user. No id, no hash, no timestamps: the
 * browser only needs to know who it is and what it may do.
 */
public record CurrentUserResponse(String username, String role) {
}

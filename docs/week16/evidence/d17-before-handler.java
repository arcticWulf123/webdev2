package com.midterm.security;

import java.io.IOException;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Signed in, but not allowed (or CSRF rejected): answer 403 JSON.
 *
 * A CSRF failure is also an AccessDeniedException. Giving it a distinct
 * message is what lets the tests tell "your role is not enough" apart from
 * "your token was missing", which is the whole point of scenario 7.
 */
@Component
public class JsonAccessDeniedHandler implements AccessDeniedHandler {

    @Override
    public void handle(HttpServletRequest request,
                       HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {

        String message = (accessDeniedException instanceof CsrfException)
                ? "Missing or invalid CSRF token"
                : "You do not have permission to perform this action";

        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(
                "{\"status\":403,\"message\":\"" + message + "\"}");
    }
}

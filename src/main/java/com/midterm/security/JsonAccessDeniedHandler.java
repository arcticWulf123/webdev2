package com.midterm.security;

import java.io.IOException;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Signed in, but not allowed: answer 403 JSON.
 *
 * A CSRF failure is also an AccessDeniedException, and the CSRF filter runs
 * BEFORE the authentication check. That order matters: with an expired session
 * a POST fails CSRF first, so the user would see "Missing or invalid CSRF token"
 * even though the real problem is "you are signed out". The page only reacts to
 * 401 by showing the sign-in form, so an anonymous CSRF failure is reported as
 * 401. A signed-in user with a genuinely wrong token still gets 403.
 */
@Component
public class JsonAccessDeniedHandler implements AccessDeniedHandler {

    @Override
    public void handle(HttpServletRequest request,
                       HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {

        if (accessDeniedException instanceof CsrfException && isAnonymous()) {
            write(response, HttpServletResponse.SC_UNAUTHORIZED,
                    "Authentication required");
            return;
        }

        String message = (accessDeniedException instanceof CsrfException)
                ? "Missing or invalid CSRF token"
                : "You do not have permission to perform this action";

        write(response, HttpServletResponse.SC_FORBIDDEN, message);
    }

    /**
     * At CSRF time the anonymous filter has not run yet, so a request without a
     * session has a null Authentication rather than an AnonymousAuthenticationToken.
     * Both count as signed out.
     */
    private static boolean isAnonymous() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null
                || authentication instanceof AnonymousAuthenticationToken
                || !authentication.isAuthenticated();
    }

    private static void write(HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(
                "{\"status\":" + status + ",\"message\":\"" + message + "\"}");
    }
}

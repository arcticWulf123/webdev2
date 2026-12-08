package com.midterm.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.midterm.dto.CsrfResponse;
import com.midterm.dto.CurrentUserResponse;
import com.midterm.dto.ErrorResponse;
import com.midterm.dto.LoginRequest;
import com.midterm.model.AppUser;
import com.midterm.repository.AppUserRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final AppUserRepository users;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextRepository securityContextRepository =
            new HttpSessionSecurityContextRepository();

    public AuthController(AuthenticationManager authenticationManager,
                          AppUserRepository users,
                          SessionAuthenticationStrategy sessionAuthenticationStrategy) {
        this.authenticationManager = authenticationManager;
        this.users = users;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
    }

    /**
     * Hands the current CSRF token to the page. CsrfFilter has already put it
     * on the request; reading the attribute avoids adding an argument resolver.
     */
    @GetMapping("/csrf")
    public CsrfResponse csrf(HttpServletRequest request) {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return new CsrfResponse(token.getHeaderName(), token.getToken());
    }

    /**
     * Verifies credentials and stores the Authentication in the server session.
     * The client receives a CurrentUserResponse, never the password or hash.
     */
    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest body,
                                   HttpServletRequest request,
                                   HttpServletResponse response) {

        try {
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(
                            body.username(), body.password()));

            // New session id + fresh CSRF token: the security state changed.
            sessionAuthenticationStrategy.onAuthentication(authentication, request, response);

            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            securityContextRepository.saveContext(context, request, response);

            AppUser user = users.findByUsername(authentication.getName()).orElseThrow();
            return ResponseEntity.ok(new CurrentUserResponse(user.getUsername(),
                    user.getRole().name()));

        } catch (AuthenticationException ex) {
            SecurityContextHolder.clearContext();
            ErrorResponse error = new ErrorResponse(
                    HttpStatus.UNAUTHORIZED.value(), "Invalid username or password", null);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(error);
        }
    }

    @GetMapping("/me")
    public CurrentUserResponse me(Authentication authentication) {
        AppUser user = users.findByUsername(authentication.getName()).orElseThrow();
        return new CurrentUserResponse(user.getUsername(), user.getRole().name());
    }
}

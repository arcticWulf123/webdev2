package com.midterm.security;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.midterm.model.AppUser;
import com.midterm.repository.AppUserRepository;

/**
 * How Spring Security finds a login. The stored hash is handed to the
 * PasswordEncoder configured in SecurityConfig for comparison; nothing here
 * ever sees the plain password.
 */
@Service
public class AppUserDetailsService implements UserDetailsService {

    private final AppUserRepository users;

    public AppUserDetailsService(AppUserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        AppUser user = users.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("No such user"));

        return User.withUsername(user.getUsername())
                .password(user.getPasswordHash())
                // roles("MANAGER") becomes the authority ROLE_MANAGER.
                .roles(user.getRole().name())
                .disabled(!user.isEnabled())
                .build();
    }
}

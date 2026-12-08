package com.midterm.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.midterm.model.AppRole;
import com.midterm.model.AppUser;
import com.midterm.repository.AppUserRepository;

/**
 * One-off account creation. Run with the "provision" profile and passwords in
 * environment variables, so no credential is ever committed or typed into a
 * file that Git tracks.
 *
 * <pre>
 * PROVISION_READER_PASSWORD=&lt;local&gt; PROVISION_MANAGER_PASSWORD=&lt;local&gt; \
 *   java -jar target/taskmanager-0.0.1-SNAPSHOT.jar --spring.profiles.active=provision
 * </pre>
 *
 * Re-running is safe: an existing username is updated, not duplicated.
 */
@Component
@Profile("provision")
public class UserProvisioner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(UserProvisioner.class);

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;
    private final ApplicationContext context;

    public UserProvisioner(AppUserRepository users,
                           PasswordEncoder passwordEncoder,
                           Environment environment,
                           ApplicationContext context) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.environment = environment;
        this.context = context;
    }

    @Override
    public void run(String... args) {
        upsert("reader", AppRole.READER, "PROVISION_READER_PASSWORD");
        upsert("manager", AppRole.MANAGER, "PROVISION_MANAGER_PASSWORD");

        log.info("Provisioning finished. Shutting down.");
        System.exit(SpringApplication.exit(context, () -> 0));
    }

    private void upsert(String username, AppRole role, String passwordVariable) {
        String password = environment.getProperty(passwordVariable);
        if (password == null || password.isBlank()) {
            throw new IllegalStateException(
                    passwordVariable + " must be set to a non-empty value for provisioning");
        }

        AppUser user = users.findByUsername(username)
                .orElseGet(() -> new AppUser(username, "", role));

        String hash = passwordEncoder.encode(password);
        user.setPasswordHash(hash);
        user.setRole(role);
        user.setEnabled(true);
        users.save(user);

        // Only the prefix is logged: enough to prove BCrypt was used, useless
        // for an attacker trying to recover the password.
        log.info("Provisioned user '{}' with role {} (hash prefix {})",
                username, role, hash.substring(0, 4));
    }
}

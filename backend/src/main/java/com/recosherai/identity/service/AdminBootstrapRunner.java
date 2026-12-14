package com.recosherai.identity.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.identity.config.SecurityProperties;
import com.recosherai.identity.domain.Role;
import com.recosherai.identity.persistence.UserRepository;

/**
 * Optional, explicit ADMIN bootstrap. It runs only when both environment
 * variables are set and no ADMIN exists. It never logs or stores the password in
 * source control, and registration always creates USER accounts.
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final SecurityProperties properties;
    private final UserRepository users;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    public AdminBootstrapRunner(
            SecurityProperties properties,
            UserRepository users,
            org.springframework.security.crypto.password.PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.hasBootstrapAdmin()) {
            return;
        }
        if (users.countByRole(Role.ADMIN) > 0) {
            log.info("Admin bootstrap skipped: an ADMIN account already exists");
            return;
        }

        String username = RegistrationService.normalizeUsername(
                properties.bootstrapAdminUsername());
        RegistrationService.validatePassword(properties.bootstrapAdminPassword());
        if (users.findByUsername(username).isPresent()) {
            throw new IllegalStateException(
                    "Bootstrap admin username already belongs to a non-admin account");
        }

        users.create(
                username,
                passwordEncoder.encode(properties.bootstrapAdminPassword()),
                Role.ADMIN);
        log.info("Bootstrapped ADMIN account '{}'", username);
    }
}

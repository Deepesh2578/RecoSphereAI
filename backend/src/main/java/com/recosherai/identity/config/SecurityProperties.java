package com.recosherai.identity.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Authentication and abuse-control configuration.
 *
 * <p>The bootstrap admin credentials are optional environment variables. They
 * are used only when no ADMIN account exists and are never logged. Leave them
 * unset in normal operation.</p>
 */
@ConfigurationProperties(prefix = "recosphere.security")
public record SecurityProperties(
        @DefaultValue("12") int bcryptStrength,
        @DefaultValue("10") int loginRateLimit,
        @DefaultValue("5") int registrationRateLimit,
        @DefaultValue("60s") Duration rateLimitWindow,
        @DefaultValue("10000") int rateLimitMaxKeys,
        String bootstrapAdminUsername,
        String bootstrapAdminPassword) {

    public SecurityProperties {
        if (bcryptStrength < 10 || bcryptStrength > 16) {
            throw new IllegalArgumentException(
                    "recosphere.security.bcrypt-strength must be between 10 and 16");
        }
        if (loginRateLimit < 1 || registrationRateLimit < 1) {
            throw new IllegalArgumentException(
                    "Authentication rate limits must be positive");
        }
        if (rateLimitWindow == null || rateLimitWindow.isNegative()
                || rateLimitWindow.isZero()) {
            throw new IllegalArgumentException(
                    "recosphere.security.rate-limit-window must be positive");
        }
        if (rateLimitMaxKeys < 100) {
            throw new IllegalArgumentException(
                    "recosphere.security.rate-limit-max-keys must be at least 100");
        }
        if (bootstrapAdminUsername != null && !bootstrapAdminUsername.isBlank()
                && (bootstrapAdminPassword == null || bootstrapAdminPassword.isBlank())) {
            throw new IllegalArgumentException(
                    "A bootstrap admin username requires a bootstrap admin password");
        }
    }

    public boolean hasBootstrapAdmin() {
        return bootstrapAdminUsername != null && !bootstrapAdminUsername.isBlank();
    }
}

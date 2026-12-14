package com.recosherai.identity.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class DeploymentValidatorTest {

    private static final String STRONG_SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void acceptsAValidRuntimeConfiguration() {
        assertDoesNotThrow(() -> DeploymentValidator.validate(validRuntime()));
    }

    @Test
    void acceptsAValidMigrationConfiguration() {
        assertDoesNotThrow(() -> DeploymentValidator.validate(validMigration()));
    }

    @Test
    void rejectsPlaceholderDatabasePassword() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("spring.datasource.password", "change-me");
        assertInvalid(environment, "placeholder");
    }

    @Test
    void rejectsShortDatabasePassword() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("spring.datasource.password", "short");
        assertInvalid(environment, "at least 16");
    }

    @Test
    void rejectsTheDevelopmentDatabaseRole() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("spring.datasource.username", "recosphere");
        assertInvalid(environment, "recosphere_app");
    }

    @Test
    void rejectsInsecureSessionCookie() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("server.servlet.session.cookie.secure", "false");
        assertInvalid(environment, "Secure");
    }

    @Test
    void rejectsMissingOrigins() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("recosphere.web-security.allowed-origins", "");
        assertInvalid(environment, "ALLOWED_ORIGINS");
    }

    @Test
    void rejectsPlainHttpOrigins() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("recosphere.web-security.allowed-origins", "http://localhost:8443");
        assertInvalid(environment, "https origins");
    }

    @Test
    void rejectsMissingTrustedProxy() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("recosphere.web-security.trusted-proxies", "");
        assertInvalid(environment, "TRUSTED_PROXIES");
    }

    @Test
    void rejectsSeedWithoutOptIn() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("spring.flyway.locations",
                "classpath:db/migration,classpath:db/seed");
        assertInvalid(environment, "opt-in");
    }

    @Test
    void allowsSeedWhenExplicitlyOptedIn() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("spring.flyway.locations",
                "classpath:db/migration,classpath:db/seed");
        environment.setProperty("recosphere.deploy.allow-seed", "true");
        assertDoesNotThrow(() -> DeploymentValidator.validate(environment));
    }

    @Test
    void rejectsRuntimeMigrations() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("spring.flyway.enabled", "true");
        assertInvalid(environment, "must not run migrations");
    }

    @Test
    void rejectsBootstrapUsernameWithoutPassword() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("recosphere.security.bootstrap-admin-username", "admin");
        assertInvalid(environment, "set together");
    }

    @Test
    void rejectsPublicOllamaHosts() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("recosphere.embedding.base-url", "https://ollama.example.com");
        assertInvalid(environment, "local/private");
    }

    @Test
    void rejectsDevProfileCombination() {
        MockEnvironment environment = validRuntime();
        environment.setActiveProfiles("deploy", "dev");
        assertInvalid(environment, "dev or test");
    }

    private static void assertInvalid(MockEnvironment environment, String expected) {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> DeploymentValidator.validate(environment));
        assertTrue(failure.getMessage().contains(expected),
                () -> "expected message to contain '" + expected + "' but was: "
                        + failure.getMessage());
    }

    private static MockEnvironment validRuntime() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("deploy");
        environment.setProperty("spring.datasource.url",
                "jdbc:postgresql://postgres:5432/recosphere");
        environment.setProperty("spring.datasource.username", "recosphere_app");
        environment.setProperty("spring.datasource.password", STRONG_SECRET);
        environment.setProperty("spring.datasource.hikari.maximum-pool-size", "10");
        environment.setProperty("server.servlet.session.cookie.secure", "true");
        environment.setProperty("server.servlet.session.cookie.http-only", "true");
        environment.setProperty("server.servlet.session.cookie.same-site", "lax");
        environment.setProperty("server.address", "0.0.0.0");
        environment.setProperty("server.forward-headers-strategy", "none");
        environment.setProperty("recosphere.web-security.allowed-origins",
                "https://localhost:8443,https://127.0.0.1:8443");
        environment.setProperty("recosphere.web-security.trusted-proxies", "172.28.0.10/32");
        environment.setProperty("spring.flyway.enabled", "false");
        environment.setProperty("spring.flyway.clean-disabled", "true");
        environment.setProperty("spring.flyway.locations", "classpath:db/migration");
        environment.setProperty("spring.jpa.hibernate.ddl-auto", "validate");
        environment.setProperty("management.endpoint.health.show-details", "never");
        environment.setProperty("server.shutdown", "graceful");
        environment.setProperty("recosphere.embedding.base-url",
                "http://host.docker.internal:11434");
        environment.setProperty("recosphere.deploy.migration-only", "false");
        environment.setProperty("recosphere.deploy.allow-seed", "false");
        environment.setProperty("recosphere.security.bootstrap-admin-username", "");
        environment.setProperty("recosphere.security.bootstrap-admin-password", "");
        return environment;
    }

    private static MockEnvironment validMigration() {
        MockEnvironment environment = validRuntime();
        environment.setProperty("spring.datasource.username", "recosphere_owner");
        environment.setProperty("spring.flyway.enabled", "true");
        environment.setProperty("spring.jpa.hibernate.ddl-auto", "none");
        environment.setProperty("recosphere.deploy.migration-only", "true");
        return environment;
    }
}

package com.recosherai.identity.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.core.env.Environment;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

import com.recosherai.identity.security.OriginPolicy;

/**
 * Fail-fast validation for the {@code deploy} profile.
 *
 * <p>Only variable names and rule descriptions appear in failures; values
 * (passwords, origins, hosts) are never echoed. This complements, but does not
 * replace, database-side privilege verification.</p>
 */
public final class DeploymentValidator {

    private static final Set<String> FORBIDDEN_PASSWORDS = Set.of(
            "change-me", "changeme", "password", "recosphere", "admin", "secret", "postgres");
    private static final Set<String> LOCAL_OLLAMA_HOSTS = Set.of(
            "localhost", "127.0.0.1", "::1", "[::1]", "host.docker.internal", "ollama");
    private static final int MIN_SECRET_LENGTH = 16;

    private DeploymentValidator() {
    }

    public static void validate(Environment environment) {
        List<String> problems = new ArrayList<>();

        if (Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> "dev".equals(profile) || "test".equals(profile))) {
            problems.add("the deploy profile must not be combined with dev or test profiles");
        }

        boolean migrationOnly = flag(environment, "recosphere.deploy.migration-only");
        validateDatabase(environment, migrationOnly, problems);
        validateCookies(environment, problems);
        validateNetworkBoundary(environment, problems);
        validateFlyway(environment, migrationOnly, problems);
        validateRuntimeShape(environment, migrationOnly, problems);
        validateBootstrap(environment, problems);
        validateOllama(environment, problems);

        if (!problems.isEmpty()) {
            throw new IllegalStateException(
                    "Refusing to start with an invalid deployment configuration:\n - "
                            + String.join("\n - ", problems));
        }
    }

    private static void validateDatabase(
            Environment environment, boolean migrationOnly, List<String> problems) {
        String url = value(environment, "spring.datasource.url");
        if (!url.startsWith("jdbc:postgresql://")) {
            problems.add("SPRING_DATASOURCE_URL/DB_URL must be a PostgreSQL JDBC URL");
        }

        String username = value(environment, "spring.datasource.username");
        String expectedRole = migrationOnly ? "recosphere_owner" : "recosphere_app";
        if (!expectedRole.equals(username)) {
            problems.add("DB user must be " + expectedRole
                    + (migrationOnly ? " for the migration step" : " for the runtime"));
        }

        String password = value(environment, "spring.datasource.password");
        String normalized = password.toLowerCase(Locale.ROOT);
        if (password.isBlank()) {
            problems.add("DB password is required");
        } else if (FORBIDDEN_PASSWORDS.contains(normalized)
                || normalized.contains("change-me")
                || normalized.contains("changeme")) {
            problems.add("DB password must not be a placeholder or default value");
        } else if (password.length() < MIN_SECRET_LENGTH) {
            problems.add("DB password must be at least " + MIN_SECRET_LENGTH + " characters");
        } else if (password.equals(username)) {
            problems.add("DB password must not equal the DB user");
        }

        String poolMax = value(environment, "spring.datasource.hikari.maximum-pool-size");
        if (!poolMax.isEmpty()) {
            try {
                int maximum = Integer.parseInt(poolMax);
                if (maximum < 1 || maximum > 50) {
                    problems.add("DB pool maximum must be between 1 and 50");
                }
            } catch (NumberFormatException exception) {
                problems.add("DB pool maximum must be numeric");
            }
        }
    }

    private static void validateCookies(Environment environment, List<String> problems) {
        if (!flag(environment, "server.servlet.session.cookie.secure")) {
            problems.add("session cookies must be Secure in deployment");
        }
        if (!flag(environment, "server.servlet.session.cookie.http-only")) {
            problems.add("session cookies must be HttpOnly in deployment");
        }
        String sameSite = value(environment, "server.servlet.session.cookie.same-site");
        if (!"lax".equalsIgnoreCase(sameSite) && !"strict".equalsIgnoreCase(sameSite)) {
            problems.add("session cookie SameSite must be lax or strict");
        }
    }

    private static void validateNetworkBoundary(Environment environment, List<String> problems) {
        String address = value(environment, "server.address");
        if (!"0.0.0.0".equals(address)) {
            problems.add("server.address must be 0.0.0.0 inside the deployment container");
        }
        if (!"none".equalsIgnoreCase(value(environment, "server.forward-headers-strategy"))) {
            problems.add("server.forward-headers-strategy must be none; use the trusted-proxy filter");
        }

        List<String> origins = OriginPolicy.split(value(environment, "recosphere.web-security.allowed-origins"));
        if (origins.isEmpty()) {
            problems.add("RECOSPHERE_ALLOWED_ORIGINS must list at least one HTTPS origin");
        } else {
            for (String origin : origins) {
                String normalized = OriginPolicy.normalize(origin);
                if (normalized == null) {
                    problems.add("RECOSPHERE_ALLOWED_ORIGINS contains an invalid origin");
                } else if (!normalized.startsWith("https://")) {
                    problems.add("RECOSPHERE_ALLOWED_ORIGINS must use https origins");
                }
            }
        }

        List<String> proxies = OriginPolicy.split(value(environment, "recosphere.web-security.trusted-proxies"));
        if (proxies.isEmpty()) {
            problems.add("RECOSPHERE_TRUSTED_PROXIES must list the reverse-proxy address or CIDR");
        } else {
            for (String proxy : proxies) {
                try {
                    new IpAddressMatcher(proxy);
                } catch (IllegalArgumentException exception) {
                    problems.add("RECOSPHERE_TRUSTED_PROXIES contains an invalid address or CIDR");
                }
            }
        }
    }

    private static void validateFlyway(
            Environment environment, boolean migrationOnly, List<String> problems) {
        boolean enabled = flag(environment, "spring.flyway.enabled");
        if (migrationOnly && !enabled) {
            problems.add("Flyway must be enabled for the migration step");
        }
        if (!migrationOnly && enabled) {
            problems.add("the runtime must not run migrations; Flyway must be disabled");
        }
        if (!flag(environment, "spring.flyway.clean-disabled")) {
            problems.add("Flyway clean must stay disabled");
        }

        String locations = value(environment, "spring.flyway.locations").toLowerCase(Locale.ROOT);
        if (locations.contains("db/seed") && !flag(environment, "recosphere.deploy.allow-seed")) {
            problems.add("the demo seed is opt-in: set DEPLOY_ALLOW_SEED=true to include db/seed");
        }
    }

    private static void validateRuntimeShape(
            Environment environment, boolean migrationOnly, List<String> problems) {
        if (!"never".equalsIgnoreCase(value(environment, "management.endpoint.health.show-details"))) {
            problems.add("health details must not be exposed in deployment");
        }
        if (!"graceful".equalsIgnoreCase(value(environment, "server.shutdown"))) {
            problems.add("graceful shutdown must be enabled");
        }
        String ddl = value(environment, "spring.jpa.hibernate.ddl-auto");
        if (migrationOnly ? !"none".equalsIgnoreCase(ddl) : !"validate".equalsIgnoreCase(ddl)) {
            problems.add(migrationOnly
                    ? "the migration step must set ddl-auto=none"
                    : "the runtime must validate the schema with ddl-auto=validate");
        }
    }

    private static void validateBootstrap(Environment environment, List<String> problems) {
        String username = value(environment, "recosphere.security.bootstrap-admin-username");
        String password = value(environment, "recosphere.security.bootstrap-admin-password");
        if (username.isBlank() != password.isBlank()) {
            problems.add("bootstrap admin username and password must be set together");
        }
        if (!password.isBlank()) {
            if (password.length() < 12) {
                problems.add("bootstrap admin password must be at least 12 characters");
            } else if (FORBIDDEN_PASSWORDS.contains(password.toLowerCase(Locale.ROOT))) {
                problems.add("bootstrap admin password must not be a placeholder");
            }
        }
    }

    private static void validateOllama(Environment environment, List<String> problems) {
        String baseUrl = value(environment, "recosphere.embedding.base-url");
        try {
            URI uri = new URI(baseUrl);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null
                    || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                problems.add("OLLAMA_BASE_URL must be a valid http(s) URL");
            } else if (!LOCAL_OLLAMA_HOSTS.contains(host.toLowerCase(Locale.ROOT))) {
                problems.add("OLLAMA_BASE_URL must stay local/private; only loopback, "
                        + "host.docker.internal, or the internal ollama service is accepted");
            }
        } catch (URISyntaxException exception) {
            problems.add("OLLAMA_BASE_URL must be a valid http(s) URL");
        }
    }

    private static String value(Environment environment, String key) {
        String raw = environment.getProperty(key);
        return raw == null ? "" : raw.trim();
    }

    private static boolean flag(Environment environment, String key) {
        return Boolean.parseBoolean(value(environment, key));
    }
}

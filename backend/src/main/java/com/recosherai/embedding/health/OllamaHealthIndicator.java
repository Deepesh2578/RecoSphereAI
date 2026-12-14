package com.recosherai.embedding.health;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.recosherai.embedding.config.EmbeddingProperties;

/**
 * Bounded Ollama availability indicator used in deployment only.
 *
 * <p>Timeouts are capped so a hung provider cannot stall the health endpoint.
 * The indicator reports reachability, not model correctness, and deliberately
 * omits exception messages and versions from its details.</p>
 */
@Component
@Profile("deploy")
public class OllamaHealthIndicator implements HealthIndicator {

    private static final Duration MAX_CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration MAX_REQUEST_TIMEOUT = Duration.ofSeconds(3);

    private final HttpClient client;
    private final URI versionUri;
    private final Duration requestTimeout;

    public OllamaHealthIndicator(EmbeddingProperties properties) {
        Duration connectTimeout = cap(properties.connectTimeout(), MAX_CONNECT_TIMEOUT);
        this.requestTimeout = cap(properties.readTimeout(), MAX_REQUEST_TIMEOUT);
        this.client = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        this.versionUri = URI.create(trimTrailingSlash(properties.baseUrl()) + "/api/version");
    }

    @Override
    public Health health() {
        try {
            HttpRequest request = HttpRequest.newBuilder(versionUri)
                    .timeout(requestTimeout)
                    .GET()
                    .build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return Health.up().build();
            }
            return Health.down().build();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return Health.down().build();
        } catch (Exception exception) {
            return Health.down().build();
        }
    }

    private static Duration cap(Duration configured, Duration maximum) {
        if (configured == null || configured.isZero() || configured.isNegative()) {
            return maximum;
        }
        return configured.compareTo(maximum) > 0 ? maximum : configured;
    }

    private static String trimTrailingSlash(String value) {
        String trimmed = value == null ? "" : value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}

package com.recosherai.embedding.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.recosherai.embedding.EmbeddingTestFixtures;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class OllamaEmbeddingProviderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicReference<String> responseBody = new AtomicReference<>();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicInteger responseStatus = new AtomicInteger(200);
    private final AtomicInteger requestCount = new AtomicInteger();
    private final AtomicInteger delayMs = new AtomicInteger();

    private HttpServer server;
    private ExecutorService executor;
    private OllamaEmbeddingProvider provider;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newFixedThreadPool(2);
        server.setExecutor(executor);
        server.createContext("/api/embed", exchange -> {
            requestCount.incrementAndGet();
            requestBody.set(new String(
                    exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                if (delayMs.get() > 0) {
                    Thread.sleep(delayMs.get());
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            byte[] body = responseBody.get() == null
                    ? new byte[0]
                    : responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus.get(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        provider = providerFor(EmbeddingTestFixtures.properties(8, 0),
                Duration.ofSeconds(2));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        executor.shutdownNow();
    }

    @Test
    void sendsDocumentedRequestAndParsesVectors() throws Exception {
        responseBody.set(embeddingsJson(2, 768));

        List<float[]> vectors = provider.embedBatch(List.of("first input", "second input"));

        assertThat(vectors).hasSize(2);
        assertThat(vectors.get(0)).hasSize(768);
        assertThat(vectors.get(1)).hasSize(768);

        JsonNode request = objectMapper.readTree(requestBody.get());
        assertThat(request.path("model").asText()).isEqualTo("nomic-embed-text:v1.5");
        assertThat(request.path("input").isArray()).isTrue();
        assertThat(request.path("input").size()).isEqualTo(2);
        assertThat(request.path("input").get(0).asText()).isEqualTo("first input");
    }

    @Test
    void rejectsBlankAndEmptyInputsWithoutCallingProvider() {
        assertThatThrownBy(() -> provider.embedBatch(List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be empty");
        assertThatThrownBy(() -> provider.embedBatch(List.of("  ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");

        assertThat(requestCount.get()).isZero();
    }

    @Test
    void rejectsBatchesAboveTheConfiguredMaximum() {
        EmbeddingProperties limited = new EmbeddingProperties(
                "nomic-embed-text", "v1.5", 768, baseUrl(),
                Duration.ofSeconds(1), Duration.ofSeconds(1), 6000, 2, 2, 0, 2);
        OllamaEmbeddingProvider limitedProvider =
                new OllamaEmbeddingProvider(limited, objectMapper);

        assertThatThrownBy(() -> limitedProvider.embedBatch(List.of("a", "b", "c")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maximum of 2");

        assertThat(requestCount.get()).isZero();
    }

    @Test
    void rejectsDimensionMismatch() {
        responseBody.set(embeddingsJson(1, 10));

        assertThatThrownBy(() -> provider.embed("input"))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessageContaining("10 dimensions")
                .hasMessageContaining("expected 768");
    }

    @Test
    void rejectsZeroVectors() {
        responseBody.set(embeddingsJson(1, 768, 0.0f));

        assertThatThrownBy(() -> provider.embed("input"))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessageContaining("zero vector");
    }

    @Test
    void rejectsVectorCountMismatch() {
        responseBody.set(embeddingsJson(1, 768));

        assertThatThrownBy(() -> provider.embedBatch(List.of("one", "two")))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessageContaining("1 vectors for 2 inputs");
    }

    @Test
    void surfacesHttpErrorsWithoutLeakingInput() {
        responseStatus.set(500);
        responseBody.set("{\"error\":\"model not loaded\"}");

        assertThatThrownBy(() -> provider.embed("sensitive text"))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessageContaining("HTTP 500")
                .hasMessageContaining("model not loaded")
                .hasMessageNotContaining("sensitive text");
    }

    @Test
    void rejectsMalformedJson() {
        responseBody.set("{not-json");

        assertThatThrownBy(() -> provider.embed("input"))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessageContaining("malformed JSON");
    }

    @Test
    void timesOutAccordingToConfiguredReadTimeout() {
        delayMs.set(1500);
        OllamaEmbeddingProvider shortTimeout = providerFor(
                EmbeddingTestFixtures.properties(8, 0), Duration.ofMillis(200));

        assertThatThrownBy(() -> shortTimeout.embed("input"))
                .isInstanceOf(EmbeddingProviderException.class)
                .hasMessageContaining("timed out");
    }

    private OllamaEmbeddingProvider providerFor(
            EmbeddingProperties properties, Duration readTimeout) {
        EmbeddingProperties configured = new EmbeddingProperties(
                properties.model(),
                properties.modelVersion(),
                properties.dimensions(),
                baseUrl(),
                Duration.ofSeconds(1),
                readTimeout,
                properties.maxInputCharacters(),
                properties.batchSize(),
                properties.maxBatchInputs(),
                properties.retryAttempts(),
                properties.defaultRunLimit());
        return new OllamaEmbeddingProvider(configured, objectMapper);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String embeddingsJson(int count, int dimensions) {
        return embeddingsJson(count, dimensions, 0.1f);
    }

    private static String embeddingsJson(int count, int dimensions, float value) {
        StringBuilder json = new StringBuilder("{\"embeddings\":[");
        for (int vector = 0; vector < count; vector++) {
            if (vector > 0) {
                json.append(',');
            }
            json.append('[');
            for (int dimension = 0; dimension < dimensions; dimension++) {
                if (dimension > 0) {
                    json.append(',');
                }
                json.append(value);
            }
            json.append(']');
        }
        json.append("]}");
        return json.toString();
    }
}

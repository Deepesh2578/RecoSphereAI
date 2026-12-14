package com.recosherai.embedding.provider;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.recosherai.embedding.config.EmbeddingProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Ollama-backed embedding provider using the documented {@code POST /api/embed}
 * endpoint.
 *
 * <p>Deliberately small and dependency-light: a JDK {@link HttpClient} plus the
 * application's Jackson 3 {@link ObjectMapper}. Provider-specific transport and
 * validation stay in this package.</p>
 */
@Component
public class OllamaEmbeddingProvider implements EmbeddingProvider {

    private static final Logger log = LoggerFactory.getLogger(OllamaEmbeddingProvider.class);
    private static final int MAX_ERROR_MESSAGE_LENGTH = 300;

    private final EmbeddingProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final EmbeddingModelDescriptor descriptor;
    private final URI embedEndpoint;

    public OllamaEmbeddingProvider(
            EmbeddingProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.descriptor = new EmbeddingModelDescriptor(
                properties.model(),
                properties.modelVersion(),
                properties.modelTag(),
                properties.dimensions(),
                properties.maxBatchInputs(),
                properties.maxInputCharacters());
        this.embedEndpoint = URI.create(
                trimTrailingSlash(properties.baseUrl()) + "/api/embed");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();
    }

    @Override
    public List<float[]> embedBatch(List<String> inputs) {
        validateInputs(inputs);

        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", descriptor.modelTag());
        ArrayNode inputArray = body.putArray("input");
        inputs.forEach(inputArray::add);

        HttpRequest request = HttpRequest.newBuilder(embedEndpoint)
                .timeout(properties.readTimeout())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException exception) {
            throw new EmbeddingProviderException(
                    "Embedding request timed out after " + properties.readTimeout(), exception);
        } catch (IOException exception) {
            throw new EmbeddingProviderException(
                    "Embedding provider is unreachable at " + properties.baseUrl(), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new EmbeddingProviderException(
                    "Embedding request was interrupted", exception);
        }

        if (response.statusCode() != 200) {
            throw new EmbeddingProviderException(
                    "Embedding provider returned HTTP " + response.statusCode()
                            + describeError(response.body()));
        }

        return parseEmbeddings(response.body(), inputs.size());
    }

    private void validateInputs(List<String> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            throw new IllegalArgumentException("Embedding input list must not be empty");
        }
        if (inputs.size() > descriptor.maxBatchInputs()) {
            throw new IllegalArgumentException(
                    "Embedding batch exceeds the configured maximum of "
                            + descriptor.maxBatchInputs());
        }
        for (int index = 0; index < inputs.size(); index++) {
            String input = inputs.get(index);
            if (input == null || input.isBlank()) {
                throw new IllegalArgumentException(
                        "Embedding input at index " + index + " must not be blank");
            }
            if (input.length() > descriptor.maxInputCharacters()) {
                throw new IllegalArgumentException(
                        "Embedding input at index " + index + " exceeds the configured maximum of "
                                + descriptor.maxInputCharacters() + " characters");
            }
        }
    }

    private List<float[]> parseEmbeddings(String responseBody, int expectedCount) {
        JsonNode root;
        try {
            root = objectMapper.readTree(responseBody);
        } catch (RuntimeException exception) {
            throw new EmbeddingProviderException(
                    "Embedding provider returned malformed JSON", exception);
        }

        JsonNode embeddings = root.path("embeddings");
        if (!embeddings.isArray()) {
            throw new EmbeddingProviderException(
                    "Embedding provider response is missing the 'embeddings' array");
        }
        if (embeddings.size() != expectedCount) {
            throw new EmbeddingProviderException(
                    "Embedding provider returned " + embeddings.size()
                            + " vectors for " + expectedCount + " inputs");
        }

        List<float[]> vectors = new ArrayList<>(expectedCount);
        for (int index = 0; index < embeddings.size(); index++) {
            JsonNode vectorNode = embeddings.get(index);
            if (!vectorNode.isArray()) {
                throw new EmbeddingProviderException(
                        "Embedding vector at index " + index + " is not an array");
            }
            if (vectorNode.size() != descriptor.dimensions()) {
                throw new EmbeddingProviderException(
                        "Embedding vector at index " + index + " has "
                                + vectorNode.size() + " dimensions; expected "
                                + descriptor.dimensions());
            }

            float[] vector = new float[vectorNode.size()];
            double squaredNorm = 0.0;
            for (int dimension = 0; dimension < vectorNode.size(); dimension++) {
                JsonNode value = vectorNode.get(dimension);
                if (!value.isNumber()) {
                    throw new EmbeddingProviderException(
                            "Embedding vector at index " + index
                                    + " contains a non-numeric value");
                }
                float component = value.floatValue();
                if (!Float.isFinite(component)) {
                    throw new EmbeddingProviderException(
                            "Embedding vector at index " + index
                                    + " contains a non-finite value");
                }
                vector[dimension] = component;
                squaredNorm += (double) component * component;
            }
            if (squaredNorm == 0.0) {
                throw new EmbeddingProviderException(
                        "Embedding vector at index " + index + " is a zero vector");
            }
            vectors.add(vector);
        }

        log.debug("Received {} embeddings with {} dimensions from {}",
                vectors.size(), descriptor.dimensions(), descriptor.modelTag());
        return vectors;
    }

    private static String describeError(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return "";
        }
        String message = responseBody.replaceAll("\\s+", " ").trim();
        if (message.length() > MAX_ERROR_MESSAGE_LENGTH) {
            message = message.substring(0, MAX_ERROR_MESSAGE_LENGTH);
        }
        return ": " + message;
    }

    private static String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    @Override
    public EmbeddingModelDescriptor descriptor() {
        return descriptor;
    }

    Duration readTimeout() {
        return properties.readTimeout();
    }
}

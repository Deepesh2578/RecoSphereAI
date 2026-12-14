package com.recosherai.embedding.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration for the local embedding pipeline.
 *
 * <p>The defaults target a single local Ollama instance. Model identity is
 * explicit so stored embeddings can be tied to the exact model and version
 * that produced them.</p>
 */
@ConfigurationProperties(prefix = "recosphere.embedding")
public record EmbeddingProperties(
        @DefaultValue("nomic-embed-text") String model,
        @DefaultValue("v1.5") String modelVersion,
        @DefaultValue("768") int dimensions,
        @DefaultValue("http://127.0.0.1:11434") String baseUrl,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("120s") Duration readTimeout,
        @DefaultValue("6000") int maxInputCharacters,
        @DefaultValue("8") int batchSize,
        @DefaultValue("16") int maxBatchInputs,
        @DefaultValue("0") int retryAttempts,
        @DefaultValue("20") int defaultRunLimit) {

    public EmbeddingProperties {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("recosphere.embedding.model must not be blank");
        }
        if (modelVersion == null || modelVersion.isBlank()) {
            throw new IllegalArgumentException(
                    "recosphere.embedding.model-version must not be blank");
        }
        if (dimensions < 1) {
            throw new IllegalArgumentException(
                    "recosphere.embedding.dimensions must be positive");
        }
        if (maxInputCharacters < 1) {
            throw new IllegalArgumentException(
                    "recosphere.embedding.max-input-characters must be positive");
        }
        if (batchSize < 1 || maxBatchInputs < 1) {
            throw new IllegalArgumentException(
                    "recosphere.embedding.batch-size and max-batch-inputs must be positive");
        }
        if (batchSize > maxBatchInputs) {
            throw new IllegalArgumentException(
                    "recosphere.embedding.batch-size must not exceed max-batch-inputs");
        }
        if (retryAttempts < 0) {
            throw new IllegalArgumentException(
                    "recosphere.embedding.retry-attempts must not be negative");
        }
        if (defaultRunLimit < 1) {
            throw new IllegalArgumentException(
                    "recosphere.embedding.default-run-limit must be positive");
        }
    }

    /** Ollama tag, for example {@code nomic-embed-text:v1.5}. */
    public String modelTag() {
        return model + ":" + modelVersion;
    }
}

package com.recosherai.embedding;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.persistence.CatalogEmbeddingCandidate;

public final class EmbeddingTestFixtures {

    public static final String MODEL = "nomic-embed-text";
    public static final String MODEL_VERSION = "v1.5";
    public static final int DIMENSIONS = 768;

    private EmbeddingTestFixtures() {
    }

    public static EmbeddingProperties properties(int batchSize, int retryAttempts) {
        return new EmbeddingProperties(
                MODEL,
                MODEL_VERSION,
                DIMENSIONS,
                "http://127.0.0.1:11434",
                Duration.ofSeconds(2),
                Duration.ofSeconds(5),
                6000,
                batchSize,
                16,
                retryAttempts,
                20);
    }

    public static CatalogEmbeddingCandidate candidate(UUID id, String title) {
        return new CatalogEmbeddingCandidate(
                id,
                title,
                "A deterministic description for " + title,
                "Movies",
                2024,
                List.of("drama", "sci-fi"),
                true,
                Instant.parse("2026-12-13T00:00:00Z"));
    }

    public static float[] vector(float base) {
        float[] vector = new float[DIMENSIONS];
        double squaredNorm = 0.0;
        for (int index = 0; index < DIMENSIONS; index++) {
            vector[index] = base + index / 10_000.0f;
            squaredNorm += (double) vector[index] * vector[index];
        }
        double norm = Math.sqrt(squaredNorm);
        for (int index = 0; index < DIMENSIONS; index++) {
            vector[index] = (float) (vector[index] / norm);
        }
        return vector;
    }
}

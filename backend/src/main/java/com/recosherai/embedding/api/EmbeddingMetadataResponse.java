package com.recosherai.embedding.api;

import java.time.Instant;
import java.util.UUID;

import com.recosherai.embedding.persistence.StoredEmbedding;

/**
 * Embedding metadata without the vector payload. Vectors remain in PostgreSQL
 * and are not exposed by this phase's API.
 */
public record EmbeddingMetadataResponse(
        UUID catalogItemId,
        String model,
        String modelVersion,
        int dimensions,
        String contentHash,
        String status,
        String failureReason,
        Instant createdAt,
        Instant updatedAt) {

    public static EmbeddingMetadataResponse from(StoredEmbedding embedding) {
        return new EmbeddingMetadataResponse(
                embedding.catalogItemId(),
                embedding.model(),
                embedding.modelVersion(),
                embedding.dimensions(),
                embedding.contentHash(),
                embedding.status().name(),
                embedding.failureReason(),
                embedding.createdAt(),
                embedding.updatedAt());
    }
}

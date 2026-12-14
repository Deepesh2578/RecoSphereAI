package com.recosherai.embedding.persistence;

import java.time.Instant;
import java.util.UUID;

/**
 * Stored embedding metadata. The vector itself is intentionally not part of
 * this record unless explicitly queried for verification.
 */
public record StoredEmbedding(
        UUID catalogItemId,
        String model,
        String modelVersion,
        int dimensions,
        String contentHash,
        EmbeddingStatus status,
        String failureReason,
        Instant createdAt,
        Instant updatedAt) {

    public boolean isReady() {
        return status == EmbeddingStatus.READY;
    }
}

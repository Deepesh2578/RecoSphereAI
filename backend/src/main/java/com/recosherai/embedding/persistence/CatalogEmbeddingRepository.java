package com.recosherai.embedding.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC persistence for pgvector embeddings.
 *
 * <p>JPA is not used for the vector column because pgvector requires an
 * explicit {@code CAST(? AS vector)} and a provider-specific type. Every
 * successful write is an upsert keyed by {@code (item, model, version)}, so
 * duplicate embeddings cannot accumulate.</p>
 */
public interface CatalogEmbeddingRepository {

    Optional<StoredEmbedding> find(UUID catalogItemId, String model, String modelVersion);

    /**
     * Inserts or replaces a valid embedding. This is only called with a
     * provider-validated vector of the expected dimension.
     */
    void upsertReady(
            UUID catalogItemId,
            String model,
            String modelVersion,
            int dimensions,
            String contentHash,
            float[] vector);

    /**
     * Records a failed generation without overwriting an existing READY row.
     */
    void recordFailure(
            UUID catalogItemId,
            String model,
            String modelVersion,
            int dimensions,
            String failureReason);

    long countByStatus(String model, String modelVersion, EmbeddingStatus status);

    long countCatalogItems(boolean activeOnly);

    void delete(UUID catalogItemId, String model, String modelVersion);

    /** Test/verification helper: raw pgvector text representation. */
    Optional<String> findVectorLiteral(UUID catalogItemId, String model, String modelVersion);

    List<StoredEmbedding> findAll(String model, String modelVersion, int limit);
}

package com.recosherai.embedding.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Detached read model used to build embedding input outside a database
 * transaction, so a slow embedding call never holds a connection.
 */
public record CatalogEmbeddingCandidate(
        UUID id,
        String title,
        String description,
        String categoryName,
        Integer releaseYear,
        List<String> tags,
        boolean active,
        Instant updatedAt) {
}

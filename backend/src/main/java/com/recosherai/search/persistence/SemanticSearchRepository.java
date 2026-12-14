package com.recosherai.search.persistence;

import java.util.List;

import com.recosherai.search.domain.SearchCandidate;

/**
 * Exact cosine retrieval over stored, compatible, READY embeddings.
 *
 * <p>No vector index is used at the current catalog size; see the search
 * documentation for the exact-versus-approximate decision and the measured
 * query plans.</p>
 */
public interface SemanticSearchRepository {

    List<SearchCandidate> search(
            float[] queryVector,
            String model,
            String modelVersion,
            int dimensions,
            boolean active,
            String categorySlug,
            int limit);

    default List<SearchCandidate> search(
            float[] queryVector,
            String model,
            String modelVersion,
            int dimensions,
            boolean active,
            int limit) {
        return search(queryVector, model, modelVersion, dimensions, active, null, limit);
    }
}

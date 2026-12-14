package com.recosherai.search.domain;

import java.util.UUID;

/**
 * One item in an independently ranked retrieval list.
 *
 * @param id    catalog item id
 * @param rank  1-based rank within its own list
 * @param score raw retriever score (cosine similarity or lexical rank value)
 */
public record SearchCandidate(UUID id, int rank, double score) {

    public SearchCandidate {
        if (id == null) {
            throw new IllegalArgumentException("Search candidate id must not be null");
        }
        if (rank < 1) {
            throw new IllegalArgumentException("Search candidate rank must be at least 1");
        }
        if (!Double.isFinite(score)) {
            throw new IllegalArgumentException("Search candidate score must be finite");
        }
    }
}

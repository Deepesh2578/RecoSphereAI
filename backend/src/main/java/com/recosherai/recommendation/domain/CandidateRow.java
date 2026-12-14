package com.recosherai.recommendation.domain;

import java.util.UUID;

/**
 * One eligible catalog row with its raw retrieval signals. Vectors never leave
 * the persistence layer; this record carries only cosine similarities and
 * catalog metadata.
 */
public record CandidateRow(
        UUID id,
        String title,
        String categorySlug,
        Integer releaseYear,
        Double positiveSimilarity,
        Double textSimilarity,
        Double negativeSimilarity,
        UUID bestPositiveItemId,
        UUID bestNegativeItemId) {
}

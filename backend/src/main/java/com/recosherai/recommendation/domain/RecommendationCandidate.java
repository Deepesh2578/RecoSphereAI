package com.recosherai.recommendation.domain;

import java.util.Set;
import java.util.UUID;

/**
 * A scored recommendation candidate. Component scores are normalized before
 * they are combined; raw cosine values are kept only for explanations and
 * diagnostics.
 */
public record RecommendationCandidate(
        UUID id,
        String title,
        String categorySlug,
        Integer releaseYear,
        double score,
        Double positiveSimilarity,
        Double textSimilarity,
        Double negativeSimilarity,
        UUID bestPositiveItemId,
        UUID bestNegativeItemId,
        boolean categoryMatch,
        Set<CandidateSource> sources,
        double negativePenalty,
        boolean discovery) implements RankedCandidate {
}

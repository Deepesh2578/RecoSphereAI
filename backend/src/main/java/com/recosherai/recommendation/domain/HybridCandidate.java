package com.recosherai.recommendation.domain;

import java.util.Set;
import java.util.UUID;

/**
 * A candidate after the content and collaborative evidence have been merged.
 * Content-only and collaborative-only candidates keep their single evidence
 * score; candidates with both signals carry a weighted average. Raw
 * similarities remain available for grounded explanations.
 */
public record HybridCandidate(
        UUID id,
        String title,
        String categorySlug,
        Integer releaseYear,
        double score,
        Double contentScore,
        Double collaborativeScore,
        int collaborativeSupport,
        Double positiveSimilarity,
        Double textSimilarity,
        Double negativeSimilarity,
        UUID bestPositiveItemId,
        UUID bestNegativeItemId,
        boolean categoryMatch,
        Set<CandidateSource> sources,
        double negativePenalty,
        boolean discovery,
        boolean collaborativeApplied) implements RankedCandidate {
}

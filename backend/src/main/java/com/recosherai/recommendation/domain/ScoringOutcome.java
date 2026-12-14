package com.recosherai.recommendation.domain;

import java.util.List;

/**
 * Scoring output, including the number of candidates fully suppressed because
 * they were too similar to a negative preference.
 */
public record ScoringOutcome(
        List<RecommendationCandidate> candidates,
        int suppressedByNegativeFeedback) {
}

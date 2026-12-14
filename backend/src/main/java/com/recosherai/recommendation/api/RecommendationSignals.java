package com.recosherai.recommendation.api;

import java.util.List;

/**
 * Grounded recommendation signals. Similarities are cosine values from the
 * stored embedding model; no vector data is exposed. Content and collaborative
 * scores are normalized to [0,1] before the hybrid stage. Collaborative
 * support is an aggregate count, never a list of users.
 */
public record RecommendationSignals(
        Double positiveSimilarity,
        Double textSimilarity,
        Double negativeSimilarity,
        boolean categoryMatch,
        List<String> sources,
        boolean negativePenaltyApplied,
        boolean discovery,
        Double contentScore,
        Double collaborativeScore,
        int collaborativeSupport,
        boolean collaborativeApplied) {

    public RecommendationSignals(
            Double positiveSimilarity,
            Double textSimilarity,
            Double negativeSimilarity,
            boolean categoryMatch,
            List<String> sources,
            boolean negativePenaltyApplied,
            boolean discovery) {
        this(positiveSimilarity, textSimilarity, negativeSimilarity, categoryMatch,
                sources, negativePenaltyApplied, discovery, null, null, 0, false);
    }
}

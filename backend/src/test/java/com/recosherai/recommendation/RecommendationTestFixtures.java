package com.recosherai.recommendation;

import com.recosherai.recommendation.config.RecommendationProperties;

public final class RecommendationTestFixtures {

    private RecommendationTestFixtures() {
    }

    public static RecommendationProperties properties() {
        return properties(1000);
    }

    public static RecommendationProperties properties(int minCandidatesForZScore) {
        return new RecommendationProperties(
                100,
                10,
                50,
                10,
                10,
                500,
                0.55,
                0.35,
                0.25,
                0.05,
                0.40,
                0.78,
                0.82,
                0.60,
                0.0,
                minCandidatesForZScore,
                0.70,
                true);
    }
}

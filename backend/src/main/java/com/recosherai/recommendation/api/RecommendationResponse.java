package com.recosherai.recommendation.api;

import java.util.List;

public record RecommendationResponse(
        String strategy,
        boolean personalized,
        boolean fallback,
        String notice,
        RecommendationApplied applied,
        List<RecommendationItem> content,
        int limit,
        long totalElements,
        boolean diversityApplied,
        String diversityMethod,
        CollaborativeMetadata collaborative) {

    public RecommendationResponse(
            String strategy,
            boolean personalized,
            boolean fallback,
            String notice,
            RecommendationApplied applied,
            List<RecommendationItem> content,
            int limit,
            long totalElements,
            boolean diversityApplied,
            String diversityMethod) {
        this(strategy, personalized, fallback, notice, applied, content, limit,
                totalElements, diversityApplied, diversityMethod,
                new CollaborativeMetadata(false, 0, 0, 0, 0, "not_evaluated"));
    }
}

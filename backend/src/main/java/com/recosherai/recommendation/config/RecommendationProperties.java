package com.recosherai.recommendation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration for content-based recommendations.
 *
 * <p>Scores are normalized before comparison. Similarity components use
 * cosine similarity, while the relevance gate uses both a conservative
 * absolute floor and a z-score relative to the eligible candidate set. The
 * local embedding model produces compressed similarities, so a single absolute
 * cutoff is not sufficient on its own.</p>
 */
@ConfigurationProperties(prefix = "recosphere.recommendation")
public record RecommendationProperties(
        @DefaultValue("100") int candidateLimit,
        @DefaultValue("10") int defaultLimit,
        @DefaultValue("50") int maxLimit,
        @DefaultValue("10") int maxPositiveItems,
        @DefaultValue("10") int maxNegativeItems,
        @DefaultValue("500") int maxTextLength,
        @DefaultValue("0.50") double positiveWeight,
        @DefaultValue("0.30") double textWeight,
        @DefaultValue("0.20") double categoryWeight,
        @DefaultValue("0.05") double multiSourceBonus,
        @DefaultValue("0.40") double negativePenaltyWeight,
        @DefaultValue("0.78") double negativeSimilarityThreshold,
        @DefaultValue("0.82") double negativeSuppressionThreshold,
        @DefaultValue("0.60") double minSimilarity,
        @DefaultValue("0.50") double minZScore,
        @DefaultValue("3") int minCandidatesForZScore,
        @DefaultValue("0.70") double mmrLambda,
        @DefaultValue("true") boolean defaultDiversity) {

    public RecommendationProperties {
        requirePositive(candidateLimit, "candidate-limit");
        requirePositive(defaultLimit, "default-limit");
        requirePositive(maxLimit, "max-limit");
        requirePositive(maxPositiveItems, "max-positive-items");
        requirePositive(maxNegativeItems, "max-negative-items");
        requirePositive(maxTextLength, "max-text-length");
        requirePositive(minCandidatesForZScore, "min-candidates-for-z-score");

        if (defaultLimit > maxLimit) {
            throw new IllegalArgumentException(
                    "recosphere.recommendation.default-limit must not exceed max-limit");
        }
        if (candidateLimit < maxLimit) {
            throw new IllegalArgumentException(
                    "recosphere.recommendation.candidate-limit must be at least max-limit");
        }
        requireUnit(positiveWeight, "positive-weight");
        requireUnit(textWeight, "text-weight");
        requireUnit(categoryWeight, "category-weight");
        requireUnit(multiSourceBonus, "multi-source-bonus");
        requireUnit(negativePenaltyWeight, "negative-penalty-weight");
        requireUnit(minSimilarity, "min-similarity");
        requireUnit(mmrLambda, "mmr-lambda");
        requireUnit(negativeSimilarityThreshold, "negative-similarity-threshold");
        requireUnit(negativeSuppressionThreshold, "negative-suppression-threshold");
        if (minZScore < 0.0) {
            throw new IllegalArgumentException(
                    "recosphere.recommendation.min-z-score must not be negative");
        }
        if (negativeSuppressionThreshold < negativeSimilarityThreshold) {
            throw new IllegalArgumentException(
                    "recosphere.recommendation.negative-suppression-threshold "
                            + "must not be below negative-similarity-threshold");
        }
        if (positiveWeight + textWeight + categoryWeight <= 0.0) {
            throw new IllegalArgumentException(
                    "At least one recommendation component weight must be positive");
        }
    }

    private static void requirePositive(int value, String name) {
        if (value < 1) {
            throw new IllegalArgumentException(
                    "recosphere.recommendation." + name + " must be positive");
        }
    }

    private static void requireUnit(double value, String name) {
        if (value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(
                    "recosphere.recommendation." + name + " must be between 0 and 1");
        }
    }
}

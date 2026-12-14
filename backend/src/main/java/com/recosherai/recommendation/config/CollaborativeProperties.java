package com.recosherai.recommendation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bounds and weights for item-item collaborative filtering over explicit
 * feedback only.
 *
 * <p>Collaborative evidence is intentionally conservative. Support must come
 * from at least two other users, so a single user's feedback can never create a
 * collaborative recommendation for themselves or expose an individual
 * preference through the response.</p>
 */
@ConfigurationProperties(prefix = "recosphere.collaborative")
public record CollaborativeProperties(
        @DefaultValue("2") int minSupport,
        @DefaultValue("2") int minSeeds,
        @DefaultValue("0.50") double saveWeight,
        @DefaultValue("0.05") double similarityFloor,
        @DefaultValue("1.0") double supportSmoothing,
        @DefaultValue("50000") int maxFeedbackRows,
        @DefaultValue("2") int queryTimeoutSeconds,
        @DefaultValue("100") int candidateLimit) {

    public CollaborativeProperties {
        if (minSupport < 2) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.min-support must be at least 2 "
                            + "so one user cannot create collaborative evidence");
        }
        if (minSeeds < 2) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.min-seeds must be at least 2");
        }
        if (minSeeds > 10) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.min-seeds must not exceed the "
                            + "recommendation API positive-item limit of 10");
        }
        if (saveWeight < 0.0 || saveWeight > 1.0) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.save-weight must be between 0 and 1");
        }
        if (similarityFloor < 0.0 || similarityFloor >= 1.0) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.similarity-floor must be at least 0 "
                            + "and below 1");
        }
        if (supportSmoothing <= 0.0) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.support-smoothing must be positive");
        }
        if (maxFeedbackRows < 1) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.max-feedback-rows must be positive");
        }
        if (queryTimeoutSeconds < 1) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.query-timeout-seconds must be positive");
        }
        if (candidateLimit < 1) {
            throw new IllegalArgumentException(
                    "recosphere.collaborative.candidate-limit must be positive");
        }
    }
}

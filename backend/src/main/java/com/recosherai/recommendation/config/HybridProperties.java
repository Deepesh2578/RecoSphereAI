package com.recosherai.recommendation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Weights for the evidence-aware hybrid ranking stage.
 *
 * <p>The hybrid score is a weighted average over the evidence that actually
 * exists for a candidate. A content-only candidate keeps its content score; a
 * collaborative-only candidate keeps its collaborative score. Only candidates
 * with both signals are blended.</p>
 */
@ConfigurationProperties(prefix = "recosphere.hybrid")
public record HybridProperties(
        @DefaultValue("0.65") double contentWeight,
        @DefaultValue("0.35") double collaborativeWeight) {

    public HybridProperties {
        requireUnit(contentWeight, "content-weight");
        requireUnit(collaborativeWeight, "collaborative-weight");
        if (contentWeight + collaborativeWeight <= 0.0) {
            throw new IllegalArgumentException(
                    "At least one hybrid weight must be positive");
        }
    }

    private static void requireUnit(double value, String name) {
        if (value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(
                    "recosphere.hybrid." + name + " must be between 0 and 1");
        }
    }
}

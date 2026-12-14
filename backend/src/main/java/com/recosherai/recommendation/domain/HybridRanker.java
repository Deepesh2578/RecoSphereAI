package com.recosherai.recommendation.domain;

import com.recosherai.recommendation.config.HybridProperties;
import com.recosherai.recommendation.config.RecommendationProperties;

/**
 * Evidence-aware hybrid ranking.
 *
 * <pre>
 * H = (w_c · I_c · c + w_f · I_f · f) / (w_c · I_c + w_f · I_f)
 * </pre>
 *
 * <p>Only evidence that exists contributes to the denominator. A content-only
 * candidate therefore keeps its content score, a collaborative-only candidate
 * keeps its collaborative score, and only candidates with both signals are
 * blended. The negative penalty is applied once to collaborative-only
 * candidates; content scores already include the Phase 6 penalty.</p>
 */
public final class HybridRanker {

    private HybridRanker() {
    }

    public static double score(
            Double contentScore,
            Double collaborativeScore,
            HybridProperties properties) {
        boolean hasContent = contentScore != null && Double.isFinite(contentScore);
        boolean hasCollaborative = collaborativeScore != null
                && Double.isFinite(collaborativeScore);
        if (!hasContent && !hasCollaborative) {
            return 0.0;
        }

        double denominator = (hasContent ? properties.contentWeight() : 0.0)
                + (hasCollaborative ? properties.collaborativeWeight() : 0.0);
        if (denominator <= 0.0) {
            return 0.0;
        }

        double numerator = (hasContent
                ? properties.contentWeight() * clamp01(contentScore)
                : 0.0)
                + (hasCollaborative
                ? properties.collaborativeWeight() * clamp01(collaborativeScore)
                : 0.0);
        return clamp01(numerator / denominator);
    }

    /**
     * Applies the existing negative-preference penalty to a collaborative-only
     * score. Callers must hard-suppress at or above the configured suppression
     * threshold; this method does not turn a suppressed candidate into a
     * positive one.
     */
    public static double applyNegativePenalty(
            double collaborativeScore,
            Double negativeSimilarity,
            RecommendationProperties properties) {
        if (negativeSimilarity == null) {
            return clamp01(collaborativeScore);
        }
        double factor = RecommendationScorer.calibrate(
                negativeSimilarity, properties.negativeSimilarityThreshold());
        return clamp01(collaborativeScore
                * (1.0 - properties.negativePenaltyWeight() * factor));
    }

    public static boolean isSuppressed(
            Double negativeSimilarity, RecommendationProperties properties) {
        return negativeSimilarity != null
                && negativeSimilarity >= properties.negativeSuppressionThreshold();
    }

    public static double clamp01(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.min(1.0, Math.max(0.0, value));
    }
}

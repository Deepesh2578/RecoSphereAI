package com.recosherai.recommendation.domain;

import com.recosherai.recommendation.config.CollaborativeProperties;

/**
 * Normalizes a raw item-item collaborative score and applies a support-based
 * confidence shrinkage.
 *
 * <pre>
 * normalized = clamp01((raw - floor) / (1 - floor))
 * confidence = support / (support + smoothing)
 * score      = normalized * confidence
 * </pre>
 *
 * <p>The support gate is enforced again here as a defensive invariant. A score
 * can never be produced from fewer than the configured minimum number of other
 * users, even if a caller passes a raw value directly.</p>
 */
public final class ItemItemCollaborativeScorer {

    private ItemItemCollaborativeScorer() {
    }

    public static double normalize(
            double rawScore, int support, CollaborativeProperties properties) {
        if (!Double.isFinite(rawScore) || rawScore <= 0.0) {
            return 0.0;
        }
        if (support < properties.minSupport()) {
            return 0.0;
        }
        double floor = properties.similarityFloor();
        double normalized = Math.min(
                1.0, Math.max(0.0, (rawScore - floor) / (1.0 - floor)));
        double confidence = support / (support + properties.supportSmoothing());
        return Math.min(1.0, Math.max(0.0, normalized * confidence));
    }
}

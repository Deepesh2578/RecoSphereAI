package com.recosherai.recommendation.domain;

import java.util.UUID;

/**
 * One bounded item-item collaborative result. {@code rawScore} is the
 * activity-damped cosine average; {@code score} is the normalized,
 * support-confidence-adjusted value used by the hybrid ranker.
 */
public record CollaborativeCandidate(
        UUID id,
        double rawScore,
        double score,
        int support) {
}

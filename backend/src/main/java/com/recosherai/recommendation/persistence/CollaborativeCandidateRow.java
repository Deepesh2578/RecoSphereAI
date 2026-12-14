package com.recosherai.recommendation.persistence;

import java.util.UUID;

/**
 * One raw collaborative result. Normalization and support confidence are
 * applied in the domain layer so the SQL stays a transparent aggregate.
 */
public record CollaborativeCandidateRow(
        UUID id,
        double rawScore,
        int support) {
}

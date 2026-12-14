package com.recosherai.recommendation.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.recosherai.identity.persistence.PositiveSeed;

/**
 * Bounded, aggregate item-item collaborative retrieval over explicit feedback.
 * Implementations must never return individual user identifiers or raw feedback
 * rows.
 */
public interface CollaborativeCandidateRepository {

    /**
     * @param userId requesting user, excluded from support counts
     * @param seeds  the requester's positive explicit-feedback seeds
     * @param excludedIds items the requester already engaged with, plus other
     *                    caller exclusions
     */
    List<CollaborativeCandidateRow> findCandidates(
            UUID userId,
            List<PositiveSeed> seeds,
            Collection<UUID> excludedIds,
            double saveWeight,
            int minSupport,
            int limit,
            int timeoutSeconds);
}

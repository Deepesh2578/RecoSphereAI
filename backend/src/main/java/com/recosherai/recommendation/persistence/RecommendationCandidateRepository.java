package com.recosherai.recommendation.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.recosherai.recommendation.domain.CandidateRow;

/**
 * Bounded, read-only candidate generation for recommendations.
 *
 * <p>Every query enforces the stored embedding identity, {@code READY} status,
 * declared and actual dimensions, and active catalog items. Vectors are read
 * only when MMR needs pairwise diversity and are never exposed through the
 * API.</p>
 */
public interface RecommendationCandidateRepository {

    List<CandidateRow> findCandidates(CandidateQuery query);

    List<CandidateRow> findDiscoveryCandidates(
            String model,
            String modelVersion,
            int dimensions,
            boolean activeOnly,
            String categorySlug,
            int limit);

    Optional<float[]> findVector(
            UUID catalogItemId, String model, String modelVersion, int dimensions);

    Map<UUID, float[]> findVectors(
            Collection<UUID> catalogItemIds,
            String model,
            String modelVersion,
            int dimensions);
}

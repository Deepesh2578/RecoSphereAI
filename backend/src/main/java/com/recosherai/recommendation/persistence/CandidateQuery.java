package com.recosherai.recommendation.persistence;

import java.util.List;
import java.util.UUID;

/**
 * Inputs for one candidate-generation query. Category preferences restrict the
 * eligible set only when there is no semantic preference; otherwise they act
 * as a scoring bonus and must not filter out stronger semantic evidence.
 */
public record CandidateQuery(
        List<UUID> positiveIds,
        List<UUID> negativeIds,
        List<UUID> excludeIds,
        List<String> preferredCategories,
        boolean restrictToPreferredCategories,
        float[] textVector,
        boolean activeOnly,
        String resultCategorySlug,
        int limit,
        String model,
        String modelVersion,
        int dimensions) {
}

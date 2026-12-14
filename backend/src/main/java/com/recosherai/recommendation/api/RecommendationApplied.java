package com.recosherai.recommendation.api;

import java.util.List;
import java.util.UUID;

/**
 * Echoes the preferences that were actually applied so a caller can see the
 * difference between supplied and usable signals. IDs are returned, vectors
 * and internal metadata are not.
 */
public record RecommendationApplied(
        UUID sourceItemId,
        List<String> categoryPreferences,
        List<UUID> positiveItemIds,
        List<UUID> negativeItemIds,
        String textPreference,
        String category,
        boolean diversity,
        int negativeSuppressedCount) {
}

package com.recosherai.recommendation.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * Explicit, request-scoped preferences. Nothing in this record is persisted or
 * associated with a user account.
 */
public record RecommendationRequest(
        @Size(max = 10) List<UUID> positiveItemIds,
        @Size(max = 10) List<UUID> negativeItemIds,
        @Size(max = 6) List<String> categoryPreferences,
        @Size(max = 500) String textPreference,
        String category,
        @Min(1) Integer limit,
        Boolean diversity) {
}

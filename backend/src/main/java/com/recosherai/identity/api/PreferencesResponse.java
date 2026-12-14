package com.recosherai.identity.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PreferencesResponse(
        List<CategoryPreferenceResponse> categories,
        String textPreference,
        List<UUID> positiveItemIds,
        List<UUID> negativeItemIds,
        Instant updatedAt) {
}

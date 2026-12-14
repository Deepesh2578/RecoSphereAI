package com.recosherai.identity.api;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdatePreferencesRequest(
        @Size(max = 6, message = "must contain at most 6 category slugs")
        List<@NotBlank String> categoryPreferences,
        @Size(max = 500, message = "must be 500 characters or fewer")
        String textPreference) {
}

package com.recosherai.embedding.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Optional controls for one controlled embedding run. All fields are optional;
 * omitted values default to safe bounds configured by the application.
 */
public record EmbeddingRunRequest(
        @Min(1) @Max(100) Integer limit,
        Boolean includeInactive,
        Boolean force) {
}

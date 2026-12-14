package com.recosherai.identity.api;

import java.time.Instant;

import com.recosherai.catalog.api.CatalogItemSummary;

public record FeedbackResponse(
        CatalogItemSummary item,
        String sentiment,
        boolean saved,
        Instant createdAt,
        Instant updatedAt) {
}

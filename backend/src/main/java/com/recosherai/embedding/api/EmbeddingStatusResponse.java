package com.recosherai.embedding.api;

import com.recosherai.embedding.service.EmbeddingStatusSummary;

public record EmbeddingStatusResponse(
        String model,
        String modelVersion,
        int dimensions,
        long totalCatalogItems,
        long activeCatalogItems,
        long ready,
        long failed,
        long missing) {

    public static EmbeddingStatusResponse from(EmbeddingStatusSummary summary) {
        return new EmbeddingStatusResponse(
                summary.model(),
                summary.modelVersion(),
                summary.dimensions(),
                summary.totalCatalogItems(),
                summary.activeCatalogItems(),
                summary.ready(),
                summary.failed(),
                summary.missing());
    }
}

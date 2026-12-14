package com.recosherai.embedding.service;

public record EmbeddingStatusSummary(
        String model,
        String modelVersion,
        int dimensions,
        long totalCatalogItems,
        long activeCatalogItems,
        long ready,
        long failed,
        long missing) {
}

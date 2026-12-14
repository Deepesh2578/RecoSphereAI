package com.recosherai.embedding.service;

public record EmbeddingRunResult(
        String model,
        String modelVersion,
        int dimensions,
        int candidates,
        int embedded,
        int skipped,
        int failed,
        long durationMs) {
}

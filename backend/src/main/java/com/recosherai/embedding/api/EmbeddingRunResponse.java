package com.recosherai.embedding.api;

import com.recosherai.embedding.service.EmbeddingRunResult;

public record EmbeddingRunResponse(
        String model,
        String modelVersion,
        int dimensions,
        int candidates,
        int embedded,
        int skipped,
        int failed,
        long durationMs) {

    public static EmbeddingRunResponse from(EmbeddingRunResult result) {
        return new EmbeddingRunResponse(
                result.model(),
                result.modelVersion(),
                result.dimensions(),
                result.candidates(),
                result.embedded(),
                result.skipped(),
                result.failed(),
                result.durationMs());
    }
}

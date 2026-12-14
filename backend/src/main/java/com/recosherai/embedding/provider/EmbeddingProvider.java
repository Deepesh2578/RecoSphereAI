package com.recosherai.embedding.provider;

import java.util.List;

/**
 * Provider-neutral embedding boundary. Application services depend only on
 * this interface so the local Ollama implementation can be replaced without
 * touching persistence or batch orchestration.
 */
public interface EmbeddingProvider {

    /**
     * Embeds a single non-blank input.
     */
    default float[] embed(String input) {
        return embedBatch(List.of(input)).getFirst();
    }

    /**
     * Embeds a bounded batch. Implementations validate input count, blank
     * entries, vector count, vector dimensions, and numeric values.
     */
    List<float[]> embedBatch(List<String> inputs);

    EmbeddingModelDescriptor descriptor();
}

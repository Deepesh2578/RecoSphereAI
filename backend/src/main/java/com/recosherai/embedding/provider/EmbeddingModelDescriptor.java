package com.recosherai.embedding.provider;

/**
 * Immutable identity of the embedding model behind a provider.
 */
public record EmbeddingModelDescriptor(
        String model,
        String modelVersion,
        String modelTag,
        int dimensions,
        int maxBatchInputs,
        int maxInputCharacters) {
}

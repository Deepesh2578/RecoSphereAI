package com.recosherai.embedding.input;

/**
 * Deterministic embedding input plus its change-detection hash.
 */
public record EmbeddingInput(String text, String contentHash, boolean truncated) {
}

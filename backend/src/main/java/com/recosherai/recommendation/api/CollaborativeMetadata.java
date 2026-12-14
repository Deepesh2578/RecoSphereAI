package com.recosherai.recommendation.api;

/**
 * Honest metadata about the collaborative stage. Counts are aggregate only;
 * no user identifier or raw feedback row is exposed. {@code reason} is null
 * when collaborative evidence was applied.
 */
public record CollaborativeMetadata(
        boolean applied,
        int seedCount,
        int candidateCount,
        int minSupport,
        int maxSupport,
        String reason) {
}

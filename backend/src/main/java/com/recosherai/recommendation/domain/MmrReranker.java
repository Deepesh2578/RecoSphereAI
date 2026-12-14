package com.recosherai.recommendation.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Deterministic Maximum Marginal Relevance reranking.
 *
 * <p>For each remaining candidate:</p>
 * <pre>
 * MMR = lambda * normalizedRelevance
 *     - (1 - lambda) * max cosine similarity to an already selected item
 * </pre>
 *
 * <p>The first item is the highest-relevance candidate. Ties are broken by
 * catalog item id ascending. The reranker operates on at most the configured
 * candidate limit, so pairwise cosine work stays bounded. If a candidate has
 * no vector, its diversity penalty is treated as zero rather than inventing a
 * similarity.</p>
 */
public final class MmrReranker {

    private MmrReranker() {
    }

    public static <T extends RankedCandidate> List<T> rerank(
            List<T> candidates,
            Map<UUID, float[]> vectors,
            double lambda) {
        if (lambda < 0.0 || lambda > 1.0) {
            throw new IllegalArgumentException("lambda must be between 0 and 1");
        }
        if (candidates == null || candidates.size() <= 1) {
            return candidates == null ? List.of() : List.copyOf(candidates);
        }

        Map<UUID, T> remaining = new LinkedHashMap<>();
        for (T candidate : candidates) {
            remaining.put(candidate.id(), candidate);
        }

        double maxRelevance = candidates.stream()
                .mapToDouble(RankedCandidate::score)
                .max()
                .orElse(0.0);

        List<T> selected = new ArrayList<>(candidates.size());
        Set<UUID> selectedIds = new HashSet<>();

        while (!remaining.isEmpty()) {
            T best = null;
            double bestScore = Double.NEGATIVE_INFINITY;

            for (T candidate : remaining.values()) {
                double relevance = maxRelevance <= 0.0
                        ? 0.0
                        : candidate.score() / maxRelevance;
                double maxSimilarity = selectedIds.isEmpty()
                        ? 0.0
                        : maxSimilarity(candidate.id(), selectedIds, vectors);
                double mmr = lambda * relevance - (1.0 - lambda) * maxSimilarity;

                if (best == null
                        || mmr > bestScore
                        || (Double.compare(mmr, bestScore) == 0
                                && candidate.id().compareTo(best.id()) < 0)) {
                    best = candidate;
                    bestScore = mmr;
                }
            }

            selected.add(best);
            selectedIds.add(best.id());
            remaining.remove(best.id());
        }

        return List.copyOf(selected);
    }

    private static double maxSimilarity(
            UUID candidateId, Set<UUID> selectedIds, Map<UUID, float[]> vectors) {
        float[] candidate = vectors.get(candidateId);
        if (candidate == null) {
            return 0.0;
        }

        double maximum = 0.0;
        for (UUID selectedId : selectedIds) {
            float[] other = vectors.get(selectedId);
            if (other == null) {
                continue;
            }
            maximum = Math.max(maximum, cosine(candidate, other));
        }
        return maximum;
    }

    /** Assumes both vectors are non-empty and finite; persistence validates them. */
    public static double cosine(float[] left, float[] right) {
        int length = Math.min(left.length, right.length);
        if (length == 0 || left.length != right.length) {
            return 0.0;
        }

        double dot = 0.0;
        double leftNorm = 0.0;
        double rightNorm = 0.0;
        for (int index = 0; index < length; index++) {
            dot += (double) left[index] * right[index];
            leftNorm += (double) left[index] * left[index];
            rightNorm += (double) right[index] * right[index];
        }
        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}

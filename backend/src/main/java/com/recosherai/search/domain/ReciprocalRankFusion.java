package com.recosherai.search.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reciprocal Rank Fusion (RRF) over independently ranked candidate lists.
 *
 * <p>Each list contributes {@code 1 / (k + rank)} for every item. The same
 * item can appear in both lists; its contributions are summed and the record
 * is emitted once. This makes fusion independent of the two retrievers' raw
 * score scales, which is important because cosine similarity and
 * {@code ts_rank_cd} are not comparable.</p>
 *
 * <p>Tie-breaking is deterministic: fused score descending, then better
 * semantic rank, then better lexical rank, then catalog item id ascending.</p>
 */
public final class ReciprocalRankFusion {

    private static final Comparator<FusedCandidate> ORDER =
            Comparator.comparingDouble(FusedCandidate::score)
                    .reversed()
                    .thenComparingInt(candidate -> rankOrMax(candidate.semanticRank()))
                    .thenComparingInt(candidate -> rankOrMax(candidate.lexicalRank()))
                    .thenComparing(FusedCandidate::id);

    private ReciprocalRankFusion() {
    }

    public static List<FusedCandidate> fuse(
            List<SearchCandidate> semantic,
            List<SearchCandidate> lexical,
            int fusionConstant) {
        if (fusionConstant < 1) {
            throw new IllegalArgumentException("fusionConstant must be positive");
        }

        Map<UUID, MutableCandidate> merged = new LinkedHashMap<>();
        apply(semantic, fusionConstant, true, merged);
        apply(lexical, fusionConstant, false, merged);

        List<FusedCandidate> fused = new ArrayList<>(merged.size());
        for (MutableCandidate candidate : merged.values()) {
            fused.add(candidate.toRecord());
        }
        fused.sort(ORDER);
        return List.copyOf(fused);
    }

    private static void apply(
            List<SearchCandidate> candidates,
            int fusionConstant,
            boolean semantic,
            Map<UUID, MutableCandidate> merged) {
        if (candidates == null || candidates.isEmpty()) {
            return;
        }

        // A single retriever must not contribute the same item twice. If a
        // caller supplies duplicates, the best (lowest) rank wins.
        Map<UUID, SearchCandidate> unique = new LinkedHashMap<>();
        for (SearchCandidate candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            unique.merge(candidate.id(), candidate,
                    (left, right) -> left.rank() <= right.rank() ? left : right);
        }

        for (SearchCandidate candidate : unique.values()) {
            double contribution = 1.0 / (fusionConstant + candidate.rank());
            MutableCandidate accumulator =
                    merged.computeIfAbsent(candidate.id(), MutableCandidate::new);
            accumulator.score += contribution;

            if (semantic) {
                accumulator.semanticRank = candidate.rank();
                accumulator.semanticScore = candidate.score();
            } else {
                accumulator.lexicalRank = candidate.rank();
                accumulator.lexicalScore = candidate.score();
            }
        }
    }

    private static int rankOrMax(Integer rank) {
        return rank == null ? Integer.MAX_VALUE : rank;
    }

    private static final class MutableCandidate {

        private final UUID id;
        private double score;
        private Integer semanticRank;
        private Integer lexicalRank;
        private Double semanticScore;
        private Double lexicalScore;

        private MutableCandidate(UUID id) {
            this.id = id;
        }

        private FusedCandidate toRecord() {
            return new FusedCandidate(
                    id,
                    score,
                    semanticRank,
                    lexicalRank,
                    semanticScore,
                    lexicalScore);
        }
    }
}

package com.recosherai.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class MmrRerankerTest {

    private static final UUID A = id("a");
    private static final UUID B = id("b");
    private static final UUID C = id("c");

    @Test
    void firstSelectionIsTheMostRelevantItem() {
        List<RecommendationCandidate> reranked = MmrReranker.rerank(
                List.of(candidate(B, 0.8), candidate(A, 0.9)),
                Map.of(A, new float[]{1f, 0f}, B, new float[]{0f, 1f}),
                0.7);

        assertThat(reranked).extracting(RecommendationCandidate::id)
                .containsExactly(A, B);
    }

    @Test
    void nearDuplicateIsDemotedInFavourOfADiverseItem() {
        List<RecommendationCandidate> reranked = MmrReranker.rerank(
                List.of(
                        candidate(A, 1.0),
                        candidate(B, 0.95),
                        candidate(C, 0.80)),
                Map.of(
                        A, new float[]{1f, 0f},
                        B, new float[]{0.999f, 0.001f},
                        C, new float[]{0f, 1f}),
                0.5);

        assertThat(reranked).extracting(RecommendationCandidate::id)
                .containsExactly(A, C, B);
    }

    @Test
    void deterministicTieBreakingUsesIdOrder() {
        float[] vector = {1f, 0f};
        List<RecommendationCandidate> reranked = MmrReranker.rerank(
                List.of(candidate(C, 0.8), candidate(A, 0.8), candidate(B, 0.8)),
                Map.of(A, vector, B, vector, C, vector),
                0.7);

        assertThat(reranked).extracting(RecommendationCandidate::id)
                .containsExactly(A, B, C);
    }

    @Test
    void missingVectorsDoNotCreateFabricatedDiversity() {
        List<RecommendationCandidate> reranked = MmrReranker.rerank(
                List.of(candidate(A, 0.9), candidate(B, 0.8)),
                Map.of(),
                0.0);

        assertThat(reranked).extracting(RecommendationCandidate::id)
                .containsExactly(A, B);
    }

    @Test
    void cosineHandlesOrthogonalAndZeroVectors() {
        assertThat(MmrReranker.cosine(new float[]{1f, 0f}, new float[]{0f, 1f}))
                .isEqualTo(0.0);
        assertThat(MmrReranker.cosine(new float[]{0f, 0f}, new float[]{1f, 0f}))
                .isEqualTo(0.0);
        assertThat(MmrReranker.cosine(new float[]{1f, 0f}, new float[]{2f, 0f}))
                .isEqualTo(1.0);
    }

    @Test
    void invalidLambdaIsRejected() {
        assertThatThrownBy(() -> MmrReranker.rerank(
                List.of(candidate(A, 0.9)), Map.of(), 1.1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static RecommendationCandidate candidate(UUID id, double score) {
        return new RecommendationCandidate(
                id, "Item " + id, "movies", 2024, score,
                0.9, null, null, null, null, false,
                Set.of(CandidateSource.POSITIVE_ITEM), 0.0, false);
    }

    private static UUID id(String suffix) {
        return UUID.fromString("00000000-0000-4000-8000-00000000000" + suffix);
    }
}

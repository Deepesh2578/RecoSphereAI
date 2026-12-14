package com.recosherai.search.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class ReciprocalRankFusionTest {

    private static final int K = 60;
    private static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-4000-8000-00000000000b");
    private static final UUID C = UUID.fromString("00000000-0000-4000-8000-00000000000c");

    @Test
    void sumsContributionsAndDeduplicatesAcrossLists() {
        List<FusedCandidate> fused = ReciprocalRankFusion.fuse(
                List.of(new SearchCandidate(A, 1, 0.91), new SearchCandidate(B, 2, 0.80)),
                List.of(new SearchCandidate(B, 1, 0.40), new SearchCandidate(C, 2, 0.30)),
                K);

        assertThat(fused).extracting(FusedCandidate::id).containsExactly(B, A, C);

        FusedCandidate b = fused.getFirst();
        assertThat(b.score()).isEqualTo(1.0 / (K + 1) + 1.0 / (K + 2));
        assertThat(b.semanticRank()).isEqualTo(2);
        assertThat(b.lexicalRank()).isEqualTo(1);
        assertThat(b.semanticScore()).isEqualTo(0.80);
        assertThat(b.lexicalScore()).isEqualTo(0.40);

        assertThat(fused.get(1).score()).isEqualTo(1.0 / (K + 1));
        assertThat(fused.get(2).score()).isEqualTo(1.0 / (K + 2));
    }

    @Test
    void semanticOnlyAndLexicalOnlyListsRetainTheirOrder() {
        List<FusedCandidate> semantic = ReciprocalRankFusion.fuse(
                List.of(new SearchCandidate(A, 1, 0.9), new SearchCandidate(B, 2, 0.8)),
                List.of(),
                K);
        assertThat(semantic).extracting(FusedCandidate::id).containsExactly(A, B);
        assertThat(semantic).allSatisfy(candidate -> {
            assertThat(candidate.matchedSemantically()).isTrue();
            assertThat(candidate.matchedLexically()).isFalse();
        });

        List<FusedCandidate> lexical = ReciprocalRankFusion.fuse(
                List.of(),
                List.of(new SearchCandidate(C, 1, 0.7), new SearchCandidate(A, 2, 0.5)),
                K);
        assertThat(lexical).extracting(FusedCandidate::id).containsExactly(C, A);
        assertThat(lexical).allSatisfy(candidate -> {
            assertThat(candidate.matchedSemantically()).isFalse();
            assertThat(candidate.matchedLexically()).isTrue();
        });
    }

    @Test
    void tiesBreakDeterministicallyBySemanticRankThenLexicalRankThenId() {
        // A and B both appear at rank 1 in exactly one list, producing equal
        // fused scores. The semantic participant must win.
        List<FusedCandidate> fused = ReciprocalRankFusion.fuse(
                List.of(new SearchCandidate(B, 1, 0.9)),
                List.of(new SearchCandidate(A, 1, 0.9)),
                K);
        assertThat(fused).extracting(FusedCandidate::id).containsExactly(B, A);

        // With identical participation and ranks, the smaller id wins.
        List<FusedCandidate> identical = ReciprocalRankFusion.fuse(
                List.of(new SearchCandidate(C, 1, 0.9), new SearchCandidate(A, 1, 0.9)),
                List.of(new SearchCandidate(C, 1, 0.9), new SearchCandidate(A, 1, 0.9)),
                K);
        assertThat(identical).extracting(FusedCandidate::id).containsExactly(A, C);
    }

    @Test
    void duplicateCandidatesWithinOneListUseTheBestRank() {
        List<FusedCandidate> fused = ReciprocalRankFusion.fuse(
                List.of(
                        new SearchCandidate(A, 3, 0.5),
                        new SearchCandidate(A, 1, 0.9)),
                List.of(),
                K);

        assertThat(fused).hasSize(1);
        assertThat(fused.getFirst().semanticRank()).isEqualTo(1);
        assertThat(fused.getFirst().score()).isEqualTo(1.0 / (K + 1));
    }

    @Test
    void emptyListsProduceAnEmptyResult() {
        assertThat(ReciprocalRankFusion.fuse(List.of(), List.of(), K)).isEmpty();
    }

    @Test
    void rejectsInvalidFusionConstant() {
        assertThatThrownBy(() -> ReciprocalRankFusion.fuse(List.of(), List.of(), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void candidateRequiresPositiveRankAndFiniteScore() {
        assertThatThrownBy(() -> new SearchCandidate(A, 0, 0.5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SearchCandidate(A, 1, Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

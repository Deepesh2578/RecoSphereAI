package com.recosherai.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.recosherai.recommendation.RecommendationTestFixtures;
import com.recosherai.recommendation.config.RecommendationProperties;

class RecommendationScorerTest {

    private static final UUID A = id("a");
    private static final UUID B = id("b");
    private static final UUID C = id("c");
    private static final UUID D = id("d");

    private final RecommendationProperties properties = RecommendationTestFixtures.properties();

    @Test
    void positiveSimilarityAboveTheFloorProducesGroundedEvidence() {
        ScoringOutcome outcome = RecommendationScorer.score(
                List.of(row(A, "movies", 0.80, null, null, null)),
                properties,
                Set.of());

        assertThat(outcome.candidates()).hasSize(1);
        RecommendationCandidate candidate = outcome.candidates().getFirst();
        assertThat(candidate.sources()).containsExactly(CandidateSource.POSITIVE_ITEM);
        assertThat(candidate.score()).isGreaterThan(0.0);
        assertThat(candidate.positiveSimilarity()).isEqualTo(0.80);
    }

    @Test
    void similarityBelowTheConfiguredFloorIsNotReturned() {
        ScoringOutcome outcome = RecommendationScorer.score(
                List.of(row(A, "movies", 0.59, null, null, null)),
                properties,
                Set.of());

        assertThat(outcome.candidates()).isEmpty();
    }

    @Test
    void categoryMatchesScoreEvenWithoutAnEmbeddingSimilarity() {
        ScoringOutcome outcome = RecommendationScorer.score(
                List.of(row(A, "movies", null, null, null, null)),
                properties,
                Set.of("movies"));

        assertThat(outcome.candidates()).hasSize(1);
        assertThat(outcome.candidates().getFirst().score()).isEqualTo(1.0);
        assertThat(outcome.candidates().getFirst().sources())
                .containsExactly(CandidateSource.CATEGORY_PREFERENCE);
    }

    @Test
    void negativeSimilarityAtOrAboveSuppressionThresholdRemovesTheCandidate() {
        ScoringOutcome outcome = RecommendationScorer.score(
                List.of(
                        row(A, "movies", 0.90, null, 0.82, null),
                        row(B, "movies", 0.90, null, 0.70, null)),
                properties,
                Set.of());

        assertThat(outcome.suppressedByNegativeFeedback()).isEqualTo(1);
        assertThat(outcome.candidates()).extracting(RecommendationCandidate::id)
                .containsExactly(B);
    }

    @Test
    void negativePenaltyLowersScoreWithoutChangingUnrelatedCandidates() {
        ScoringOutcome neutral = RecommendationScorer.score(
                List.of(row(A, "movies", 0.90, null, 0.70, null)),
                properties,
                Set.of());
        ScoringOutcome penalized = RecommendationScorer.score(
                List.of(
                        row(A, "movies", 0.90, null, 0.80, null),
                        row(B, "movies", 0.90, null, 0.70, null)),
                properties,
                Set.of());

        double withoutPenalty = neutral.candidates().getFirst().score();
        double a = score(penalized, A);
        double b = score(penalized, B);
        assertThat(a).isLessThan(withoutPenalty);
        assertThat(a).isLessThan(b);
        assertThat(b).isGreaterThan(0.0);
    }

    @Test
    void multiSourceEvidenceIsReportedWhenBothSignalsContribute() {
        ScoringOutcome outcome = RecommendationScorer.score(
                List.of(row(A, "movies", 0.80, 0.75, null, null)),
                properties,
                Set.of());

        assertThat(outcome.candidates().getFirst().sources())
                .containsExactlyInAnyOrder(
                        CandidateSource.POSITIVE_ITEM,
                        CandidateSource.TEXT_PREFERENCE);
    }

    @Test
    void zScoreGateKeepsOnlyTheStrongerCandidatesWhenEnoughEvidenceExists() {
        RecommendationProperties gated = RecommendationTestFixtures.properties(3);
        ScoringOutcome outcome = RecommendationScorer.score(
                List.of(
                        row(A, "movies", 0.80, null, null, null),
                        row(B, "movies", 0.70, null, null, null),
                        row(C, "movies", 0.65, null, null, null)),
                gated,
                Set.of());

        assertThat(outcome.candidates()).extracting(RecommendationCandidate::id)
                .containsExactly(A);
    }

    @Test
    void equalEvidenceSkipsTheRelativeGateAndUsesDeterministicIdTieBreaking() {
        RecommendationProperties gated = RecommendationTestFixtures.properties(3);
        ScoringOutcome outcome = RecommendationScorer.score(
                List.of(
                        row(C, "movies", 0.80, null, null, null),
                        row(A, "movies", 0.80, null, null, null),
                        row(B, "movies", 0.80, null, null, null)),
                gated,
                Set.of());

        assertThat(outcome.candidates()).extracting(RecommendationCandidate::id)
                .containsExactly(A, B, C);
    }

    @Test
    void contradictoryCategoryAndNegativeEvidenceStillSuppressesTheCandidate() {
        ScoringOutcome outcome = RecommendationScorer.score(
                List.of(row(A, "movies", 0.80, null, 0.90, null)),
                properties,
                Set.of("movies"));

        assertThat(outcome.candidates()).isEmpty();
        assertThat(outcome.suppressedByNegativeFeedback()).isEqualTo(1);
    }

    @Test
    void emptyInputProducesNoCandidates() {
        assertThat(RecommendationScorer.score(List.of(), properties, Set.of()).candidates())
                .isEmpty();
    }

    private static double score(ScoringOutcome outcome, UUID id) {
        return outcome.candidates().stream()
                .filter(candidate -> candidate.id().equals(id))
                .findFirst()
                .orElseThrow()
                .score();
    }

    private static CandidateRow row(
            UUID id,
            String category,
            Double positive,
            Double text,
            Double negative,
            UUID bestPositive) {
        return new CandidateRow(
                id, "Item " + id, category, 2024,
                positive, text, negative, bestPositive, null);
    }

    private static UUID id(String suffix) {
        return UUID.fromString("00000000-0000-4000-8000-00000000000" + suffix);
    }
}

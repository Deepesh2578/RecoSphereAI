package com.recosherai.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.recosherai.recommendation.config.CollaborativeProperties;
import com.recosherai.recommendation.config.HybridProperties;

class ItemItemCollaborativeScorerTest {

    private final CollaborativeProperties properties = new CollaborativeProperties(
            2, 2, 0.50, 0.05, 1.0, 50_000, 2, 100);

    @Test
    void supportBelowTheConfiguredMinimumNeverProducesAScore() {
        assertThat(ItemItemCollaborativeScorer.normalize(0.90, 1, properties))
                .isEqualTo(0.0);
        assertThat(ItemItemCollaborativeScorer.normalize(0.90, 0, properties))
                .isEqualTo(0.0);
    }

    @Test
    void rawSimilarityAtOrBelowTheFloorIsClippedToZero() {
        assertThat(ItemItemCollaborativeScorer.normalize(0.05, 2, properties))
                .isEqualTo(0.0);
        assertThat(ItemItemCollaborativeScorer.normalize(0.01, 5, properties))
                .isEqualTo(0.0);
    }

    @Test
    void normalizationAndSupportConfidenceAreExplicit() {
        // normalized = (0.50 - 0.05) / (1 - 0.05) = 0.473684...
        // confidence = 2 / (2 + 1) = 0.666666...
        double expected = (0.50 - 0.05) / (1.0 - 0.05) * (2.0 / 3.0);
        assertThat(ItemItemCollaborativeScorer.normalize(0.50, 2, properties))
                .isCloseTo(expected, org.assertj.core.data.Offset.offset(1.0e-12));
    }

    @Test
    void moreSupportIncreasesConfidenceButNeverExceedsOne() {
        double twoUsers = ItemItemCollaborativeScorer.normalize(0.80, 2, properties);
        double fiveUsers = ItemItemCollaborativeScorer.normalize(0.80, 5, properties);
        double hugeSupport = ItemItemCollaborativeScorer.normalize(0.99, 1_000_000, properties);

        assertThat(fiveUsers).isGreaterThan(twoUsers);
        assertThat(hugeSupport).isLessThanOrEqualTo(1.0);
    }

    @Test
    void invalidRawScoresAreTreatedAsNoEvidence() {
        assertThat(ItemItemCollaborativeScorer.normalize(Double.NaN, 2, properties))
                .isEqualTo(0.0);
        assertThat(ItemItemCollaborativeScorer.normalize(
                Double.POSITIVE_INFINITY, 2, properties)).isEqualTo(0.0);
        assertThat(ItemItemCollaborativeScorer.normalize(-0.50, 2, properties))
                .isEqualTo(0.0);
    }

    @Test
    void supportOfOneTransitiveUserIsRejectedByConfiguration() {
        assertThatThrownBy(() -> new CollaborativeProperties(
                1, 2, 0.50, 0.05, 1.0, 50_000, 2, 100))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("min-support");
    }

    @Test
    void atLeastTwoSeedsAreRequiredToProtectIndividualFeedback() {
        assertThatThrownBy(() -> new CollaborativeProperties(
                2, 1, 0.50, 0.05, 1.0, 50_000, 2, 100))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("min-seeds");
    }

    @Test
    void hybridWeightsAreValidated() {
        assertThatThrownBy(() -> new HybridProperties(1.5, 0.35))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("content-weight");
        assertThatThrownBy(() -> new HybridProperties(0.65, -0.1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("collaborative-weight");
    }
}

package com.recosherai.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.recosherai.recommendation.RecommendationTestFixtures;
import com.recosherai.recommendation.config.HybridProperties;
import com.recosherai.recommendation.config.RecommendationProperties;

class HybridRankerTest {

    private final HybridProperties hybrid = new HybridProperties(0.65, 0.35);
    private final RecommendationProperties properties = RecommendationTestFixtures.properties();

    @Test
    void contentOnlyCandidatesKeepTheirContentScore() {
        assertThat(HybridRanker.score(0.80, null, hybrid)).isEqualTo(0.80);
    }

    @Test
    void collaborativeOnlyCandidatesKeepTheirCollaborativeScore() {
        assertThat(HybridRanker.score(null, 0.40, hybrid))
                .isCloseTo(0.40, org.assertj.core.data.Offset.offset(1.0e-12));
    }

    @Test
    void bothSignalsAreBlendedByTheConfiguredWeights() {
        double expected = 0.65 * 0.80 + 0.35 * 0.40;
        assertThat(HybridRanker.score(0.80, 0.40, hybrid))
                .isCloseTo(expected, org.assertj.core.data.Offset.offset(1.0e-12));
    }

    @Test
    void noEvidenceProducesNoScore() {
        assertThat(HybridRanker.score(null, null, hybrid)).isEqualTo(0.0);
        assertThat(HybridRanker.score(Double.NaN, null, hybrid)).isEqualTo(0.0);
    }

    @Test
    void combinationIsClampedToTheUnitInterval() {
        HybridProperties unit = new HybridProperties(1.0, 1.0);
        assertThat(HybridRanker.score(1.5, 1.5, unit)).isEqualTo(1.0);
        assertThat(HybridRanker.score(-0.5, -0.5, unit)).isEqualTo(0.0);
    }

    @Test
    void negativeSimilarityPenalizesCollaborativeOnlyCandidates() {
        // calibrate(0.90, 0.78) = (0.12) / (0.22) = 0.5454...
        double factor = (0.90 - 0.78) / (1.0 - 0.78);
        double expected = 0.50 * (1.0 - 0.40 * factor);
        assertThat(HybridRanker.applyNegativePenalty(0.50, 0.90, properties))
                .isCloseTo(expected, org.assertj.core.data.Offset.offset(1.0e-12));
    }

    @Test
    void negativePenaltyIsNotAppliedWithoutNegativeEvidence() {
        assertThat(HybridRanker.applyNegativePenalty(0.50, null, properties))
                .isEqualTo(0.50);
    }

    @Test
    void suppressionThresholdIsExplicitAndInclusive() {
        assertThat(HybridRanker.isSuppressed(0.82, properties)).isTrue();
        assertThat(HybridRanker.isSuppressed(0.8199, properties)).isFalse();
        assertThat(HybridRanker.isSuppressed(null, properties)).isFalse();
    }
}

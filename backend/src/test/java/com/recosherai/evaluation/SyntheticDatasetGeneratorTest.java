package com.recosherai.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SyntheticDatasetGeneratorTest {

    @Test
    void sameSeedProducesAnIdenticalDataset() {
        DatasetSpec spec = DatasetSpec.mediumSparse();
        SyntheticDataset first = SyntheticDatasetGenerator.generate(spec);
        SyntheticDataset second = SyntheticDatasetGenerator.generate(spec);

        assertThat(second.fingerprint()).isEqualTo(first.fingerprint());
    }

    @Test
    void differentSeedProducesADifferentDataset() {
        SyntheticDataset first = SyntheticDatasetGenerator.generate(DatasetSpec.smallDense());
        SyntheticDataset second = SyntheticDatasetGenerator.generate(
                new DatasetSpec("small-dense-alt", 9999L, 24, 40, 4,
                        0.8, 5.0, 0.03, 0.05, 0.20, 0, 0, 0, 12, 22));

        assertThat(second.fingerprint()).isNotEqualTo(first.fingerprint());
    }

    @Test
    void holdoutIsDisjointFromTrainingForEveryUser() {
        for (DatasetSpec spec : DatasetSpec.all()) {
            SyntheticDataset dataset = SyntheticDatasetGenerator.generate(spec);
            for (SyntheticUser user : dataset.users()) {
                Set<UUID> trainItems = new LinkedHashSet<>(user.trainLikes());
                trainItems.addAll(user.trainDislikes());
                for (UUID heldOut : dataset.holdoutFor(user.id())) {
                    assertThat(trainItems)
                            .as("%s / %s holdout leakage", spec.name(), user.username())
                            .doesNotContain(heldOut);
                }
            }
        }
    }

    @Test
    void coldUsersHaveNoTrainingFeedback() {
        for (DatasetSpec spec : DatasetSpec.all()) {
            SyntheticDataset dataset = SyntheticDatasetGenerator.generate(spec);
            for (UUID coldUser : dataset.coldUsers()) {
                long rows = dataset.train().stream()
                        .filter(feedback -> feedback.userId().equals(coldUser))
                        .count();
                assertThat(rows).as("%s cold user training rows", spec.name()).isZero();
            }
        }
    }

    @Test
    void coldItemsHaveNoTrainingFeedbackButCanBeHeldOut() {
        SyntheticDataset dataset =
                SyntheticDatasetGenerator.generate(DatasetSpec.coldHeavy());

        for (UUID coldItem : dataset.coldItems()) {
            long rows = dataset.train().stream()
                    .filter(feedback -> feedback.itemId().equals(coldItem))
                    .count();
            assertThat(rows).isZero();
        }
        assertThat(dataset.coldHoldoutItems()).isNotEmpty();
    }

    @Test
    void everyWarmUserHasAtLeastTwoPositiveSeeds() {
        for (DatasetSpec spec : DatasetSpec.all()) {
            SyntheticDataset dataset = SyntheticDatasetGenerator.generate(spec);
            for (SyntheticUser user : dataset.users()) {
                if (dataset.coldUsers().contains(user.id())) {
                    continue;
                }
                assertThat(user.trainPositiveCount())
                        .as("%s / %s positive seeds", spec.name(), user.username())
                        .isGreaterThanOrEqualTo(2);
            }
        }
    }

    @Test
    void embeddingsAreFiniteAndUnitNormalized() {
        SyntheticDataset dataset =
                SyntheticDatasetGenerator.generate(DatasetSpec.smallDense());

        for (SyntheticItem item : dataset.items()) {
            double norm = 0.0;
            for (float value : item.embedding()) {
                assertThat(Float.isFinite(value)).isTrue();
                norm += (double) value * value;
            }
            assertThat(Math.sqrt(norm)).isCloseTo(1.0, within(1.0e-5));
        }
    }

    @Test
    void popularitySkewConcentratesInteractionsMoreThanUniformSampling() {
        DatasetSpec uniform = new DatasetSpec("uniform", 4242L, 40, 80, 5,
                0.0, 2.0, 0.05, 0.05, 0.20, 0, 0, 0, 5, 15);
        DatasetSpec skewed = new DatasetSpec("skewed", 4242L, 40, 80, 5,
                1.6, 2.0, 0.05, 0.05, 0.20, 0, 0, 0, 5, 15);

        double uniformGini = interactionGini(
                SyntheticDatasetGenerator.generate(uniform));
        double skewedGini = interactionGini(
                SyntheticDatasetGenerator.generate(skewed));

        assertThat(skewedGini).isGreaterThan(uniformGini);
    }

    @Test
    void everySpecProducesValidStructures() {
        for (DatasetSpec spec : DatasetSpec.all()) {
            SyntheticDataset dataset = SyntheticDatasetGenerator.generate(spec);
            assertThat(dataset.categories()).hasSize(spec.categoryCount());
            assertThat(dataset.items()).hasSize(spec.itemCount());
            assertThat(dataset.users()).hasSize(spec.userCount());
            assertThat(dataset.train()).isNotEmpty();
            assertThat(dataset.holdout()).isNotEmpty();
        }
    }

    private static double interactionGini(SyntheticDataset dataset) {
        Map<UUID, Integer> counts = new LinkedHashMap<>();
        dataset.items().forEach(item -> counts.put(item.id(), 0));
        dataset.train().forEach(row -> counts.merge(row.itemId(), 1, Integer::sum));
        List<Double> values = counts.values().stream()
                .map(Integer::doubleValue)
                .toList();
        return EvaluationMetrics.gini(values);
    }

    private static org.assertj.core.data.Offset<Double> within(double value) {
        return org.assertj.core.data.Offset.offset(value);
    }
}

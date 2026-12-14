package com.recosherai.evaluation;

/**
 * Deterministic synthetic dataset configuration.
 *
 * <p>Popularity uses a Zipf-like weight over a random item permutation, so
 * low-rank items are exponentially more likely. Affinity multiplies the weight
 * of a user's preferred categories. Noise mixes uniform sampling into the
 * interaction process. None of these knobs model real users; they exist to make
 * evaluation distributions varied instead of uniformly easy.</p>
 */
public record DatasetSpec(
        String name,
        long seed,
        int userCount,
        int itemCount,
        int categoryCount,
        double popularityAlpha,
        double affinityStrength,
        double noiseRate,
        double dislikeRate,
        double holdoutFraction,
        int coldUsers,
        int coldItems,
        int conflictingUsers,
        int minTrainItems,
        int maxTrainItems) {

    public DatasetSpec {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        if (userCount < 4 || itemCount < 8 || categoryCount < 2 || categoryCount > itemCount) {
            throw new IllegalArgumentException("dataset is too small");
        }
        if (popularityAlpha < 0.0 || affinityStrength < 1.0) {
            throw new IllegalArgumentException("invalid popularity or affinity");
        }
        if (noiseRate < 0.0 || noiseRate > 1.0
                || dislikeRate < 0.0 || dislikeRate > 0.5
                || holdoutFraction < 0.0 || holdoutFraction > 0.5) {
            throw new IllegalArgumentException("invalid rate");
        }
        if (coldUsers < 0 || coldUsers >= userCount
                || coldItems < 0 || coldItems >= itemCount
                || conflictingUsers < 0 || conflictingUsers > userCount - coldUsers) {
            throw new IllegalArgumentException("invalid cold/conflicting counts");
        }
        if (minTrainItems < 4 || maxTrainItems < minTrainItems
                || maxTrainItems >= itemCount) {
            throw new IllegalArgumentException("invalid train density");
        }
    }

    public static DatasetSpec smallDense() {
        return new DatasetSpec("small-dense", 9001L, 24, 40, 4,
                0.8, 5.0, 0.03, 0.05, 0.20, 0, 0, 0, 12, 22);
    }

    public static DatasetSpec mediumSparse() {
        return new DatasetSpec("medium-sparse", 9002L, 40, 80, 5,
                1.0, 3.0, 0.08, 0.08, 0.25, 3, 6, 0, 4, 12);
    }

    public static DatasetSpec popularitySkewed() {
        return new DatasetSpec("popularity-skewed", 9003L, 40, 80, 5,
                1.4, 2.0, 0.05, 0.05, 0.20, 2, 4, 0, 5, 15);
    }

    public static DatasetSpec noisyConflicting() {
        return new DatasetSpec("noisy-conflicting", 9004L, 40, 70, 5,
                1.0, 2.5, 0.25, 0.20, 0.25, 3, 4, 8, 5, 14);
    }

    public static DatasetSpec coldHeavy() {
        return new DatasetSpec("cold-heavy", 9005L, 36, 70, 5,
                1.1, 3.0, 0.10, 0.08, 0.25, 12, 10, 2, 4, 9);
    }

    public static java.util.List<DatasetSpec> all() {
        return java.util.List.of(
                smallDense(),
                mediumSparse(),
                popularitySkewed(),
                noisyConflicting(),
                coldHeavy());
    }
}

package com.recosherai.evaluation;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Deterministic synthetic dataset generator.
 *
 * <p>Datasets vary popularity skew, user/item density, category affinity,
 * noise, dislikes, conflicting holdouts, and cold-start counts. Item vectors are
 * clustered around category centroids with Gaussian noise, so cosine geometry is
 * correlated but not orthogonal. Same seed and spec always produce the same
 * dataset.</p>
 */
public final class SyntheticDatasetGenerator {

    public static final int DIMENSIONS = 768;
    private static final double CLUSTER_NOISE = 0.02;

    private SyntheticDatasetGenerator() {
    }

    public static SyntheticDataset generate(DatasetSpec spec) {
        Random random = new Random(spec.seed());
        List<SyntheticCategory> categories = categories(spec);
        float[][] centroids = centroids(spec, random);
        List<SyntheticItem> items = items(spec, random, categories, centroids);
        double[] popularity = popularity(spec, random);
        int[] itemCategories = items.stream()
                .mapToInt(SyntheticItem::categoryIndex)
                .toArray();

        int coldUserStart = spec.userCount() - spec.coldUsers();
        int coldItemStart = spec.itemCount() - spec.coldItems();
        Set<UUID> coldItems = new LinkedHashSet<>();
        Set<Integer> coldItemIndexes = new LinkedHashSet<>();
        for (int index = coldItemStart; index < spec.itemCount(); index++) {
            coldItems.add(items.get(index).id());
            coldItemIndexes.add(index);
        }

        Map<UUID, Set<UUID>> holdout = new LinkedHashMap<>();
        List<SyntheticUser> users = new ArrayList<>();
        List<SyntheticFeedback> train = new ArrayList<>();

        for (int userIndex = 0; userIndex < spec.userCount(); userIndex++) {
            UUID userId = userId(spec, userIndex);
            String username = username(spec, userIndex);
            int primary = userIndex % spec.categoryCount();
            int secondary = (primary + 1 + random.nextInt(spec.categoryCount() - 1))
                    % spec.categoryCount();
            boolean cold = userIndex >= coldUserStart;
            boolean conflicting = !cold
                    && userIndex < coldUserStart
                    && userIndex < spec.conflictingUsers();

            if (cold) {
                users.add(new SyntheticUser(userId, username, primary, secondary,
                        List.of(), List.of()));
                holdout.put(userId, sampleHoldout(
                        spec, random, items, popularity, itemCategories,
                        primary, secondary, false, 2, Set.of()));
                continue;
            }

            int target = spec.minTrainItems()
                    + random.nextInt(spec.maxTrainItems() - spec.minTrainItems() + 1);
            double[] weights = affinityWeights(
                    spec, popularity, itemCategories, primary, secondary);

            List<Integer> selected = new ArrayList<>();
            Set<Integer> chosen = new LinkedHashSet<>(coldItemIndexes);
            while (selected.size() < target) {
                List<Integer> batch = sample(
                        random, 1,
                        random.nextDouble() < spec.noiseRate()
                                ? uniformWeights(spec.itemCount())
                                : weights,
                        chosen);
                if (batch.isEmpty()) {
                    break;
                }
                selected.add(batch.getFirst());
                chosen.add(batch.getFirst());
            }

            List<UUID> likes = new ArrayList<>();
            List<UUID> dislikes = new ArrayList<>();
            for (int itemIndex : selected) {
                UUID itemId = items.get(itemIndex).id();
                if (random.nextDouble() < spec.dislikeRate()) {
                    dislikes.add(itemId);
                } else {
                    likes.add(itemId);
                }
            }

            // Every warm user must be able to satisfy the two-seed gate.
            while (likes.size() < 2) {
                List<Integer> extra = sample(random, 1, weights, chosen);
                if (extra.isEmpty()) {
                    break;
                }
                chosen.add(extra.getFirst());
                likes.add(items.get(extra.getFirst()).id());
            }

            int holdCount = Math.max(1,
                    (int) Math.round(likes.size() * spec.holdoutFraction()));
            holdCount = Math.min(holdCount, Math.max(0, likes.size() - 2));
            Set<UUID> excluded = new LinkedHashSet<>(likes);
            excluded.addAll(dislikes);
            holdout.put(userId, sampleHoldout(
                    spec, random, items, popularity, itemCategories,
                    primary, secondary, conflicting, holdCount, excluded));

            users.add(new SyntheticUser(userId, username, primary, secondary,
                    List.copyOf(likes), List.copyOf(dislikes)));
            likes.forEach(item -> train.add(new SyntheticFeedback(userId, item, "LIKE")));
            dislikes.forEach(item ->
                    train.add(new SyntheticFeedback(userId, item, "DISLIKE")));
        }

        // Cold items have no training feedback. A few users still have a
        // future/held-out interaction so cold-item recall is measurable.
        if (!coldItems.isEmpty()) {
            train.removeIf(feedback -> coldItems.contains(feedback.itemId()));
            holdout.values().forEach(values -> values.removeAll(coldItems));
            List<Integer> warmUsers = new ArrayList<>();
            for (int index = 0; index < coldUserStart; index++) {
                warmUsers.add(index);
            }
            int cursor = 0;
            for (int itemIndex = coldItemStart; itemIndex < spec.itemCount(); itemIndex++) {
                int category = items.get(itemIndex).categoryIndex();
                List<Integer> matching = warmUsers.stream()
                        .filter(index -> {
                            SyntheticUser user = users.get(index);
                            return user.primaryCategory() == category
                                    || user.secondaryCategory() == category;
                        })
                        .toList();
                List<Integer> targets = matching.isEmpty() ? warmUsers : matching;
                if (targets.isEmpty()) {
                    continue;
                }
                int count = Math.min(2, targets.size());
                for (int offset = 0; offset < count; offset++) {
                    int userIndex = targets.get((cursor + offset) % targets.size());
                    holdout.get(users.get(userIndex).id())
                            .add(items.get(itemIndex).id());
                }
                cursor++;
            }
        }

        Set<UUID> coldUsers = new LinkedHashSet<>();
        for (int index = coldUserStart; index < spec.userCount(); index++) {
            coldUsers.add(users.get(index).id());
        }

        return new SyntheticDataset(
                spec,
                categories,
                items,
                users,
                train,
                holdout,
                coldUsers,
                coldItems);
    }

    public static List<SyntheticDataset> generateAll(List<DatasetSpec> specs) {
        return specs.stream().map(SyntheticDatasetGenerator::generate).toList();
    }

    private static List<SyntheticCategory> categories(DatasetSpec spec) {
        List<SyntheticCategory> categories = new ArrayList<>();
        for (int index = 0; index < spec.categoryCount(); index++) {
            categories.add(new SyntheticCategory(
                    uuid(spec.name(), "category", index),
                    "cat" + index,
                    "Category " + index));
        }
        return categories;
    }

    private static float[][] centroids(DatasetSpec spec, Random random) {
        float[][] centroids = new float[spec.categoryCount()][DIMENSIONS];
        for (int category = 0; category < spec.categoryCount(); category++) {
            for (int dimension = 0; dimension < DIMENSIONS; dimension++) {
                centroids[category][dimension] =
                        (float) random.nextGaussian();
            }
            normalize(centroids[category]);
        }
        return centroids;
    }

    private static List<SyntheticItem> items(
            DatasetSpec spec,
            Random random,
            List<SyntheticCategory> categories,
            float[][] centroids) {
        List<SyntheticItem> items = new ArrayList<>();
        for (int index = 0; index < spec.itemCount(); index++) {
            int category = index < spec.categoryCount()
                    ? index
                    : random.nextInt(spec.categoryCount());
            float[] embedding = new float[DIMENSIONS];
            for (int dimension = 0; dimension < DIMENSIONS; dimension++) {
                embedding[dimension] = centroids[category][dimension]
                        + (float) (random.nextGaussian() * CLUSTER_NOISE);
            }
            normalize(embedding);
            items.add(new SyntheticItem(
                    uuid(spec.name(), "item", index),
                    "Item " + index,
                    categories.get(category).slug(),
                    category,
                    true,
                    embedding));
        }
        return items;
    }

    private static double[] popularity(DatasetSpec spec, Random random) {
        List<Integer> order = new ArrayList<>();
        for (int index = 0; index < spec.itemCount(); index++) {
            order.add(index);
        }
        Collections.shuffle(order, random);
        double[] weights = new double[spec.itemCount()];
        for (int rank = 0; rank < order.size(); rank++) {
            weights[order.get(rank)] =
                    1.0 / Math.pow(rank + 1.0, spec.popularityAlpha());
        }
        return weights;
    }

    private static double[] affinityWeights(
            DatasetSpec spec,
            double[] popularity,
            int[] itemCategories,
            int primary,
            int secondary) {
        double[] weights = new double[popularity.length];
        for (int index = 0; index < weights.length; index++) {
            boolean preferred = itemCategories[index] == primary
                    || itemCategories[index] == secondary;
            weights[index] = popularity[index]
                    * (preferred ? spec.affinityStrength() : 1.0);
        }
        return weights;
    }

    private static double[] uniformWeights(int size) {
        double[] weights = new double[size];
        java.util.Arrays.fill(weights, 1.0);
        return weights;
    }

    private static Set<UUID> sampleHoldout(
            DatasetSpec spec,
            Random random,
            List<SyntheticItem> items,
            double[] popularity,
            int[] itemCategories,
            int primary,
            int secondary,
            boolean conflicting,
            int count,
            Set<UUID> excludedItems) {
        LinkedHashSet<UUID> holdout = new LinkedHashSet<>();
        if (count <= 0) {
            return holdout;
        }
        Set<Integer> excludedIndexes = new LinkedHashSet<>();
        for (int index = 0; index < items.size(); index++) {
            if (excludedItems.contains(items.get(index).id())) {
                excludedIndexes.add(index);
            }
        }

        double[] weights;
        if (conflicting) {
            int conflictCategory = (primary + 2) % spec.categoryCount();
            if (conflictCategory == primary || conflictCategory == secondary) {
                conflictCategory = (primary + 3) % spec.categoryCount();
            }
            weights = new double[items.size()];
            for (int index = 0; index < weights.length; index++) {
                weights[index] = itemCategories[index] == conflictCategory
                        ? 1.0
                        : 0.0;
            }
        } else {
            weights = affinityWeights(spec, popularity, itemCategories, primary, secondary);
        }

        List<Integer> chosen = sample(random, count, weights, excludedIndexes);
        for (int index : chosen) {
            holdout.add(items.get(index).id());
        }
        return holdout;
    }

    private static List<Integer> sample(
            Random random, int count, double[] weights, Set<Integer> excluded) {
        List<Integer> candidates = new ArrayList<>();
        for (int index = 0; index < weights.length; index++) {
            if (!excluded.contains(index) && weights[index] > 0.0) {
                candidates.add(index);
            }
        }
        List<Integer> chosen = new ArrayList<>();
        while (chosen.size() < count && !candidates.isEmpty()) {
            double total = 0.0;
            for (int index : candidates) {
                total += weights[index];
            }
            if (total <= 0.0) {
                break;
            }
            double target = random.nextDouble() * total;
            double cumulative = 0.0;
            int pickedPosition = candidates.size() - 1;
            for (int position = 0; position < candidates.size(); position++) {
                cumulative += weights[candidates.get(position)];
                if (target <= cumulative) {
                    pickedPosition = position;
                    break;
                }
            }
            chosen.add(candidates.remove(pickedPosition));
        }
        return chosen;
    }

    private static void normalize(float[] vector) {
        double norm = 0.0;
        for (float value : vector) {
            norm += (double) value * value;
        }
        if (norm <= 0.0) {
            vector[0] = 1f;
            return;
        }
        double divisor = Math.sqrt(norm);
        for (int index = 0; index < vector.length; index++) {
            vector[index] = (float) (vector[index] / divisor);
        }
    }

    private static UUID userId(DatasetSpec spec, int index) {
        return uuid(spec.name(), "user", index);
    }

    private static String username(DatasetSpec spec, int index) {
        return "eval_" + spec.name().replace('-', '_') + "_user_" + index;
    }

    private static UUID uuid(String dataset, String kind, int index) {
        return UUID.nameUUIDFromBytes(
                (dataset + ":" + kind + ":" + index).getBytes(StandardCharsets.UTF_8));
    }
}

package com.recosherai.evaluation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable synthetic dataset. Training feedback is the only interaction data
 * that may be persisted. {@code holdout} is evaluation-only and must never be
 * written to the database or used for seeds, similarities, or candidate
 * generation.
 */
public record SyntheticDataset(
        DatasetSpec spec,
        List<SyntheticCategory> categories,
        List<SyntheticItem> items,
        List<SyntheticUser> users,
        List<SyntheticFeedback> train,
        Map<UUID, Set<UUID>> holdout,
        Set<UUID> coldUsers,
        Set<UUID> coldItems) {

    public SyntheticDataset {
        categories = List.copyOf(categories);
        items = List.copyOf(items);
        users = List.copyOf(users);
        train = List.copyOf(train);
        Map<UUID, Set<UUID>> copied = new LinkedHashMap<>();
        holdout.forEach((key, value) -> copied.put(key, Set.copyOf(value)));
        holdout = Map.copyOf(copied);
        coldUsers = Set.copyOf(coldUsers);
        coldItems = Set.copyOf(coldItems);
    }

    public List<UUID> itemIds() {
        return items.stream().map(SyntheticItem::id).toList();
    }

    public Map<UUID, float[]> vectors() {
        Map<UUID, float[]> vectors = new LinkedHashMap<>();
        for (SyntheticItem item : items) {
            vectors.put(item.id(), item.embedding());
        }
        return vectors;
    }

    public Map<UUID, SyntheticUser> usersById() {
        Map<UUID, SyntheticUser> byId = new LinkedHashMap<>();
        for (SyntheticUser user : users) {
            byId.put(user.id(), user);
        }
        return byId;
    }

    public Set<UUID> holdoutFor(UUID userId) {
        return holdout.getOrDefault(userId, Set.of());
    }

    /**
     * Deterministic structural fingerprint. Float arrays are compared by their
     * bit pattern so two independently generated datasets with the same seed
     * can be checked for exact equality.
     */
    public String fingerprint() {
        StringBuilder builder = new StringBuilder();
        builder.append(spec).append('\n');
        for (SyntheticCategory category : categories) {
            builder.append("c:").append(category.slug()).append('|')
                    .append(category.name()).append('\n');
        }
        for (SyntheticItem item : items) {
            builder.append("i:").append(item.id()).append('|')
                    .append(item.title()).append('|')
                    .append(item.categorySlug()).append('|')
                    .append(item.active()).append('|')
                    .append(Arrays.hashCode(item.embedding())).append('\n');
        }
        for (SyntheticUser user : users) {
            builder.append("u:").append(user.id()).append('|')
                    .append(user.username()).append('|')
                    .append(user.primaryCategory()).append('|')
                    .append(user.secondaryCategory()).append('|')
                    .append(user.trainLikes()).append('|')
                    .append(user.trainDislikes()).append('\n');
        }
        for (SyntheticFeedback feedback : train) {
            builder.append("f:").append(feedback.userId()).append('|')
                    .append(feedback.itemId()).append('|')
                    .append(feedback.sentiment()).append('\n');
        }
        List<UUID> orderedUsers = new ArrayList<>(holdout.keySet());
        orderedUsers.sort(UUID::compareTo);
        for (UUID userId : orderedUsers) {
            List<UUID> orderedItems = new ArrayList<>(holdout.get(userId));
            orderedItems.sort(UUID::compareTo);
            builder.append("h:").append(userId).append('|')
                    .append(orderedItems).append('\n');
        }
        List<UUID> orderedColdUsers = new ArrayList<>(coldUsers);
        orderedColdUsers.sort(UUID::compareTo);
        List<UUID> orderedColdItems = new ArrayList<>(coldItems);
        orderedColdItems.sort(UUID::compareTo);
        builder.append("cu:").append(orderedColdUsers).append('\n');
        builder.append("ci:").append(orderedColdItems).append('\n');
        return builder.toString();
    }

    public Set<UUID> coldHoldoutItems() {
        Set<UUID> result = new LinkedHashSet<>();
        for (Set<UUID> values : holdout.values()) {
            for (UUID item : values) {
                if (coldItems.contains(item)) {
                    result.add(item);
                }
            }
        }
        return result;
    }
}

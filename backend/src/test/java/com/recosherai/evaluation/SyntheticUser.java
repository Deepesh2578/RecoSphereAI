package com.recosherai.evaluation;

import java.util.List;
import java.util.UUID;

/**
 * A synthetic account. {@code trainLikes} and {@code trainDislikes} are the only
 * signals available to the pipeline; held-out interactions are tracked on the
 * dataset and are never persisted.
 */
public record SyntheticUser(
        UUID id,
        String username,
        int primaryCategory,
        int secondaryCategory,
        List<UUID> trainLikes,
        List<UUID> trainDislikes) {

    public int trainPositiveCount() {
        return trainLikes.size();
    }
}

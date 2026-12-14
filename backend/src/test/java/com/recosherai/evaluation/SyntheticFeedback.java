package com.recosherai.evaluation;

import java.util.UUID;

/** One explicit feedback row that is persisted for training. */
public record SyntheticFeedback(UUID userId, UUID itemId, String sentiment) {
}

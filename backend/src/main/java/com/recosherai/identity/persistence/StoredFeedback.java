package com.recosherai.identity.persistence;

import java.time.Instant;
import java.util.UUID;

public record StoredFeedback(
        UUID itemId,
        String sentiment,
        boolean saved,
        Instant createdAt,
        Instant updatedAt) {
}

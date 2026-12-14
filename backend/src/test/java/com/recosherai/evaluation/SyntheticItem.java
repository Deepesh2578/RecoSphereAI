package com.recosherai.evaluation;

import java.util.UUID;

public record SyntheticItem(
        UUID id,
        String title,
        String categorySlug,
        int categoryIndex,
        boolean active,
        float[] embedding) {
}

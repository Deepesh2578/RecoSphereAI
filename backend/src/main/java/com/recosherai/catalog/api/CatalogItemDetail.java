package com.recosherai.catalog.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CatalogItemDetail(
        UUID id,
        String title,
        String description,
        UUID categoryId,
        String categorySlug,
        String categoryName,
        Integer releaseYear,
        boolean active,
        List<String> tags,
        Instant createdAt,
        Instant updatedAt) {
}

package com.recosherai.catalog.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.recosherai.catalog.domain.CatalogItem;

public record CatalogItemSummary(
        UUID id,
        String title,
        UUID categoryId,
        String categorySlug,
        String categoryName,
        Integer releaseYear,
        boolean active,
        List<String> tags,
        Instant createdAt,
        Instant updatedAt) {

    public static CatalogItemSummary from(CatalogItem item) {
        return new CatalogItemSummary(
                item.getId(),
                item.getTitle(),
                item.getCategory().getId(),
                item.getCategory().getSlug(),
                item.getCategory().getName(),
                item.getReleaseYear(),
                item.isActive(),
                item.getTags().stream().sorted().toList(),
                item.getCreatedAt(),
                item.getUpdatedAt());
    }
}

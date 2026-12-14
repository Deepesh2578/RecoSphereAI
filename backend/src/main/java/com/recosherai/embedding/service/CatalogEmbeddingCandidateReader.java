package com.recosherai.embedding.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.embedding.persistence.CatalogEmbeddingCandidate;

/**
 * Loads detached catalog snapshots for embedding. Keeping the read in a short
 * transaction avoids holding a database connection during HTTP calls.
 */
@Service
@Transactional(readOnly = true)
public class CatalogEmbeddingCandidateReader {

    private final CatalogItemRepository items;

    public CatalogEmbeddingCandidateReader(CatalogItemRepository items) {
        this.items = items;
    }

    public List<CatalogEmbeddingCandidate> load(
            String model, String modelVersion, int limit, boolean includeInactive) {
        List<UUID> ids = items.findEmbeddingCandidateIds(
                model, modelVersion, includeInactive, limit);
        if (ids.isEmpty()) {
            return List.of();
        }

        Map<UUID, CatalogItem> loaded = items.findAllWithDetailsByIdIn(ids).stream()
                .collect(Collectors.toMap(CatalogItem::getId, Function.identity()));

        return ids.stream()
                .map(loaded::get)
                .filter(Objects::nonNull)
                .map(this::toCandidate)
                .toList();
    }

    private CatalogEmbeddingCandidate toCandidate(CatalogItem item) {
        return new CatalogEmbeddingCandidate(
                item.getId(),
                item.getTitle(),
                item.getDescription(),
                item.getCategory().getName(),
                item.getReleaseYear(),
                item.getTags().stream().sorted().toList(),
                item.isActive(),
                item.getUpdatedAt());
    }
}

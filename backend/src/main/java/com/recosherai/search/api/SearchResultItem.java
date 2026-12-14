package com.recosherai.search.api;

import com.recosherai.catalog.api.CatalogItemSummary;

/**
 * One ranked search result. The catalog item is nested so the search envelope
 * can add ranking metadata without exposing vectors or embedding internals.
 */
public record SearchResultItem(
        CatalogItemSummary item,
        int rank,
        String mode,
        SearchSignals signals,
        String explanation) {
}

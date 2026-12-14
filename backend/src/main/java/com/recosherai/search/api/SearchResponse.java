package com.recosherai.search.api;

import java.util.List;

/**
 * Search response envelope.
 *
 * <p>{@code degraded} is true when the requested hybrid mode could not run
 * one retriever and the response contains the other retriever's results only.
 * {@code notice} explains that condition in user-facing terms. A request that
 * loses both retrievers returns HTTP 503 instead of a misleading empty page.</p>
 */
public record SearchResponse(
        String query,
        String mode,
        boolean degraded,
        String notice,
        List<SearchResultItem> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {
}

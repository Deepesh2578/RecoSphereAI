package com.recosherai.recommendation.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic discovery ordering.
 *
 * <p>No popularity or behavioral signal exists in this phase, so discovery is
 * explicitly catalog-based: within each category the newest release year comes
 * first (unknown years last, title then id break ties), and categories are
 * interleaved round-robin by slug so one large category cannot dominate the
 * page. This is a transparent fallback, not a personalized ranking.</p>
 */
public final class DiscoveryOrdering {

    private DiscoveryOrdering() {
    }

    public static List<CandidateRow> roundRobin(List<CandidateRow> orderedRows) {
        if (orderedRows == null || orderedRows.isEmpty()) {
            return List.of();
        }

        Map<String, List<CandidateRow>> byCategory = new LinkedHashMap<>();
        for (CandidateRow row : orderedRows) {
            String category = row.categorySlug() == null ? "" : row.categorySlug();
            byCategory.computeIfAbsent(category, ignored -> new ArrayList<>()).add(row);
        }

        List<CandidateRow> ordered = new ArrayList<>(orderedRows.size());
        int index = 0;
        boolean added;
        do {
            added = false;
            for (List<CandidateRow> group : byCategory.values()) {
                if (index < group.size()) {
                    ordered.add(group.get(index));
                    added = true;
                }
            }
            index++;
        } while (added);

        return List.copyOf(ordered);
    }
}

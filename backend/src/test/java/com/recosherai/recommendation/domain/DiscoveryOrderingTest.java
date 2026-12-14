package com.recosherai.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class DiscoveryOrderingTest {

    @Test
    void interleavesCategoriesRoundRobin() {
        List<CandidateRow> ordered = DiscoveryOrdering.roundRobin(List.of(
                row("a1", "audio", 2024),
                row("a2", "audio", 2023),
                row("b1", "books", 2024),
                row("b2", "books", 2022),
                row("c1", "games", 2024)));

        assertThat(ordered).extracting(CandidateRow::title)
                .containsExactly("a1", "b1", "c1", "a2", "b2");
    }

    @Test
    void emptyInputIsSafe() {
        assertThat(DiscoveryOrdering.roundRobin(List.of())).isEmpty();
        assertThat(DiscoveryOrdering.roundRobin(null)).isEmpty();
    }

    private static CandidateRow row(String title, String category, int year) {
        return new CandidateRow(
                UUID.nameUUIDFromBytes(title.getBytes()),
                title, category, year, null, null, null, null, null);
    }
}

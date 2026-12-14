package com.recosherai.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

class CatalogServiceSortTest {

    @Test
    void defaultsToNewestFirst() {
        assertThat(CatalogService.parseSort(null))
                .isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt"));
        assertThat(CatalogService.parseSort("  "))
                .isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    @Test
    void acceptsAllowListedFieldAndDirection() {
        assertThat(CatalogService.parseSort("title,asc"))
                .isEqualTo(Sort.by(Sort.Direction.ASC, "title"));
        assertThat(CatalogService.parseSort("releaseYear,desc"))
                .isEqualTo(Sort.by(Sort.Direction.DESC, "releaseYear"));
    }

    @Test
    void defaultsToAscendingWhenDirectionIsOmitted() {
        assertThat(CatalogService.parseSort("title"))
                .isEqualTo(Sort.by(Sort.Direction.ASC, "title"));
    }

    @Test
    void rejectsUnknownFields() {
        assertThatThrownBy(() -> CatalogService.parseSort("description,asc"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported sort field");
    }

    @Test
    void rejectsInvalidDirectionsAndExtraSegments() {
        assertThatThrownBy(() -> CatalogService.parseSort("title,sideways"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid sort direction");
        assertThatThrownBy(() -> CatalogService.parseSort("title,asc,extra"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid sort format");
    }
}

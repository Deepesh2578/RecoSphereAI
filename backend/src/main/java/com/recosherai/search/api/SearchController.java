package com.recosherai.search.api;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.recosherai.search.config.SearchProperties;
import com.recosherai.search.service.SearchService;

import jakarta.validation.constraints.Min;

/**
 * Public, read-only hybrid search. The endpoint exposes only catalog fields
 * and grounded ranking metadata; stored vectors and embedding internals are
 * never returned.
 */
@RestController
@RequestMapping("/api/v1/search")
@Validated
public class SearchController {

    private final SearchService searchService;
    private final SearchProperties searchProperties;

    public SearchController(SearchService searchService, SearchProperties searchProperties) {
        this.searchService = searchService;
        this.searchProperties = searchProperties;
    }

    @GetMapping
    public SearchResponse search(
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "hybrid") String mode,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(required = false) @Min(1) Integer size) {
        int resolvedSize = size == null ? searchProperties.defaultPageSize() : size;
        return searchService.search(q, mode, category, active, page, resolvedSize);
    }
}

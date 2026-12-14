package com.recosherai.search.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import com.recosherai.catalog.api.CatalogItemSummary;
import com.recosherai.common.api.ApiExceptionHandler;
import com.recosherai.search.config.SearchProperties;
import com.recosherai.search.service.SearchService;
import com.recosherai.search.service.SearchUnavailableException;

class SearchControllerTest {

    private static final UUID ITEM_ID =
            UUID.fromString("20000000-0000-4000-8000-000000000009");

    private SearchService searchService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        searchService = mock(SearchService.class);

        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders
                .standaloneSetup(new SearchController(
                        searchService,
                        new SearchProperties(60, 50, 10, 50, 200)))
                .setControllerAdvice(new ApiExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    void returnsTheSearchEnvelopeAndForwardsDefaults() throws Exception {
        when(searchService.search(eq("lantern"), eq("hybrid"), eq(null), eq(null), eq(0), eq(10)))
                .thenReturn(response());

        mockMvc.perform(get("/api/v1/search").param("q", "lantern"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("lantern"))
                .andExpect(jsonPath("$.mode").value("hybrid"))
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].rank").value(1))
                .andExpect(jsonPath("$.content[0].mode").value("hybrid"))
                .andExpect(jsonPath("$.content[0].item.title").value("Lantern Harbor"))
                .andExpect(jsonPath("$.content[0].item.categoryName").value("Games"))
                .andExpect(jsonPath("$.content[0].signals.semantic").value(true))
                .andExpect(jsonPath("$.content[0].signals.lexical").value(true))
                .andExpect(jsonPath("$.content[0].signals.semanticRank").value(1))
                .andExpect(jsonPath("$.content[0].signals.lexicalRank").value(2))
                .andExpect(jsonPath("$.content[0].explanation").value("Matched by both."));

        verify(searchService).search("lantern", "hybrid", null, null, 0, 10);
    }

    @Test
    void forwardsEveryQueryParameter() throws Exception {
        when(searchService.search(eq("ocean"), eq("semantic"), eq("documentaries"),
                eq(false), eq(2), eq(5))).thenReturn(response());

        mockMvc.perform(get("/api/v1/search")
                        .param("q", "ocean")
                        .param("mode", "semantic")
                        .param("category", "documentaries")
                        .param("active", "false")
                        .param("page", "2")
                        .param("size", "5"))
                .andExpect(status().isOk());

        verify(searchService).search("ocean", "semantic", "documentaries", false, 2, 5);
    }

    @Test
    void usesTheConfiguredDefaultPageSize() throws Exception {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        MockMvc configured = MockMvcBuilders
                .standaloneSetup(new SearchController(
                        searchService,
                        new SearchProperties(60, 50, 7, 50, 200)))
                .setControllerAdvice(new ApiExceptionHandler())
                .setValidator(validator)
                .build();

        when(searchService.search(eq("lantern"), eq("hybrid"), eq(null), eq(null), eq(0), eq(7)))
                .thenReturn(response());

        configured.perform(get("/api/v1/search").param("q", "lantern"))
                .andExpect(status().isOk());

        verify(searchService).search("lantern", "hybrid", null, null, 0, 7);
    }

    @Test
    void validationErrorsUseTheSharedErrorEnvelope() throws Exception {
        when(searchService.search(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new IllegalArgumentException("q must not be blank"));

        mockMvc.perform(get("/api/v1/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("q must not be blank"))
                .andExpect(jsonPath("$.path").value("/api/v1/search"));
    }

    @Test
    void unknownModeReturns400() throws Exception {
        when(searchService.search(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new IllegalArgumentException(
                        "Unsupported search mode 'fuzzy'. Allowed: hybrid, semantic, lexical"));

        mockMvc.perform(get("/api/v1/search").param("q", "lantern").param("mode", "fuzzy"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Unsupported search mode 'fuzzy'. Allowed: hybrid, semantic, lexical"));
    }

    @Test
    void unavailableSearchReturnsAStructured503() throws Exception {
        when(searchService.search(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new SearchUnavailableException("Search is temporarily unavailable"));

        mockMvc.perform(get("/api/v1/search").param("q", "lantern"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.error").value("Service Unavailable"))
                .andExpect(jsonPath("$.message").value("Search is temporarily unavailable"));
    }

    @Test
    void rejectsNonNumericPagingParameters() throws Exception {
        mockMvc.perform(get("/api/v1/search").param("q", "lantern").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Invalid value for parameter 'page'"));
    }

    private static SearchResponse response() {
        CatalogItemSummary item = new CatalogItemSummary(
                ITEM_ID,
                "Lantern Harbor",
                UUID.fromString("10000000-0000-4000-8000-000000000005"),
                "games",
                "Games",
                2023,
                true,
                List.of("cooperative", "puzzle"),
                Instant.parse("2026-12-13T00:00:00Z"),
                Instant.parse("2026-12-13T00:00:00Z"));

        SearchResultItem result = new SearchResultItem(
                item,
                1,
                "hybrid",
                new SearchSignals(true, true, 1, 2, 0.813, 0.42),
                "Matched by both.");

        return new SearchResponse(
                "lantern", "hybrid", false, null, List.of(result), 0, 10, 1, 1);
    }
}

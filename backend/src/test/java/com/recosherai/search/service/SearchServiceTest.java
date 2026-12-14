package com.recosherai.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.domain.Category;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.embedding.EmbeddingTestFixtures;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.embedding.provider.EmbeddingProviderException;
import com.recosherai.search.api.SearchResponse;
import com.recosherai.search.config.SearchProperties;
import com.recosherai.search.domain.SearchCandidate;
import com.recosherai.search.persistence.LexicalSearchRepository;
import com.recosherai.search.persistence.SemanticSearchRepository;

class SearchServiceTest {

    private static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-4000-8000-00000000000b");
    private static final UUID C = UUID.fromString("00000000-0000-4000-8000-00000000000c");
    private static final String MODEL = EmbeddingTestFixtures.MODEL;
    private static final String VERSION = EmbeddingTestFixtures.MODEL_VERSION;
    private static final int DIMENSIONS = EmbeddingTestFixtures.DIMENSIONS;

    private SemanticSearchRepository semantic;
    private LexicalSearchRepository lexical;
    private CatalogItemRepository catalog;
    private EmbeddingProvider provider;
    private EmbeddingProperties embeddingProperties;
    private SearchService service;
    private Map<UUID, CatalogItem> catalogItems;

    @BeforeEach
    void setUp() {
        semantic = mock(SemanticSearchRepository.class);
        lexical = mock(LexicalSearchRepository.class);
        catalog = mock(CatalogItemRepository.class);
        provider = mock(EmbeddingProvider.class);

        embeddingProperties = EmbeddingTestFixtures.properties(8, 0);
        SearchProperties searchProperties = new SearchProperties(60, 50, 10, 50, 200);
        service = new SearchService(
                semantic,
                lexical,
                catalog,
                provider,
                embeddingProperties,
                searchProperties);

        when(provider.descriptor()).thenReturn(new EmbeddingModelDescriptor(
                MODEL, VERSION, MODEL + ":" + VERSION, DIMENSIONS, 16, 6000));
        when(provider.embed(anyString())).thenReturn(EmbeddingTestFixtures.vector(0.1f));

        catalogItems = new LinkedHashMap<>();
        catalogItems.put(A, item(A, "Lantern Harbor"));
        catalogItems.put(B, item(B, "Mapping the Deep"));
        catalogItems.put(C, item(C, "Midnight Frequency"));

        when(catalog.findAllWithDetailsByIdIn(any())).thenAnswer(invocation -> {
            Collection<UUID> ids = invocation.getArgument(0);
            return ids.stream()
                    .map(catalogItems::get)
                    .filter(Objects::nonNull)
                    .toList();
        });
    }

    @Test
    void semanticModeEmbedsTheNormalizedQueryOnceAndUsesCompatibleEmbeddings() {
        when(semantic.search(any(float[].class), eq(MODEL), eq(VERSION), eq(DIMENSIONS),
                eq(true), eq("movies"), eq(50)))
                .thenReturn(List.of(new SearchCandidate(A, 1, 0.91)));

        SearchResponse response = service.search(
                "  A   lighthouse ", "semantic", " MOVIES ", null, 0, 10);

        assertThat(response.query()).isEqualTo("A lighthouse");
        assertThat(response.mode()).isEqualTo("semantic");
        assertThat(response.degraded()).isFalse();
        assertThat(response.notice()).isNull();
        assertThat(response.totalElements()).isEqualTo(1);
        assertThat(response.totalPages()).isEqualTo(1);
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().getFirst().rank()).isEqualTo(1);
        assertThat(response.content().getFirst().item().title()).isEqualTo("Lantern Harbor");
        assertThat(response.content().getFirst().signals().semantic()).isTrue();
        assertThat(response.content().getFirst().signals().lexical()).isFalse();
        assertThat(response.content().getFirst().signals().semanticSimilarity())
                .isEqualTo(0.91);
        assertThat(response.content().getFirst().explanation())
                .isEqualTo("Matched by semantic similarity (semantic rank 1); "
                        + "no lexical term match.");

        verify(provider, times(1)).embed("A lighthouse");
        verifyNoInteractions(lexical);
    }

    @Test
    void lexicalModeDoesNotInvokeTheEmbeddingProvider() {
        when(lexical.search(eq("lantern"), eq(true), isNull(), eq(50)))
                .thenReturn(List.of(new SearchCandidate(A, 1, 0.33)));

        SearchResponse response = service.search("lantern", "lexical", null, null, 0, 10);

        assertThat(response.mode()).isEqualTo("lexical");
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().getFirst().signals().lexical()).isTrue();
        assertThat(response.content().getFirst().signals().semantic()).isFalse();
        assertThat(response.content().getFirst().explanation())
                .isEqualTo("Matched by lexical terms (lexical rank 1); "
                        + "no semantic match.");

        verifyNoInteractions(provider);
        verifyNoInteractions(semantic);
    }

    @Test
    void hybridModeFusesIndependentRankingsAndDeduplicatesItems() {
        when(semantic.search(any(float[].class), eq(MODEL), eq(VERSION), eq(DIMENSIONS),
                eq(true), isNull(), eq(50)))
                .thenReturn(List.of(
                        new SearchCandidate(A, 1, 0.92),
                        new SearchCandidate(B, 2, 0.81)));
        when(lexical.search(eq("a query"), eq(true), isNull(), eq(50)))
                .thenReturn(List.of(
                        new SearchCandidate(B, 1, 0.44),
                        new SearchCandidate(C, 2, 0.31)));

        SearchResponse response = service.search("a query", null, null, null, 0, 10);

        assertThat(response.mode()).isEqualTo("hybrid");
        assertThat(response.degraded()).isFalse();
        assertThat(response.totalElements()).isEqualTo(3);
        assertThat(response.content()).extracting(result -> result.item().id())
                .containsExactly(B, A, C);
        assertThat(response.content()).extracting(result -> result.rank())
                .containsExactly(1, 2, 3);

        var best = response.content().getFirst();
        assertThat(best.signals().semantic()).isTrue();
        assertThat(best.signals().lexical()).isTrue();
        assertThat(best.signals().semanticRank()).isEqualTo(2);
        assertThat(best.signals().lexicalRank()).isEqualTo(1);
        assertThat(best.explanation()).isEqualTo(
                "Matched by both semantic similarity (semantic rank 2) "
                        + "and lexical terms (lexical rank 1).");
    }

    @Test
    void hybridModeFallsBackToLexicalWhenQueryEmbeddingFails() {
        when(provider.embed(anyString()))
                .thenThrow(new EmbeddingProviderException("ollama is down"));
        when(lexical.search(eq("lantern"), eq(true), isNull(), eq(50)))
                .thenReturn(List.of(new SearchCandidate(A, 1, 0.30)));

        SearchResponse response = service.search("lantern", "hybrid", null, null, 0, 10);

        assertThat(response.degraded()).isTrue();
        assertThat(response.notice()).contains("Semantic ranking is temporarily unavailable");
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().getFirst().signals().lexical()).isTrue();
        assertThat(response.content().getFirst().signals().semantic()).isFalse();

        verify(semantic, never()).search(any(float[].class), anyString(), anyString(),
                eq(DIMENSIONS), anyBoolean(), any(), eq(50));
    }

    @Test
    void semanticModeReturns503EquivalentWhenQueryEmbeddingFails() {
        when(provider.embed(anyString()))
                .thenThrow(new EmbeddingProviderException("ollama is down"));

        assertThatThrownBy(() -> service.search("lantern", "semantic", null, null, 0, 10))
                .isInstanceOf(SearchUnavailableException.class)
                .hasMessageContaining("Semantic search is temporarily unavailable");
    }

    @Test
    void providerIdentityMismatchIsTreatedAsUnavailable() {
        when(provider.descriptor()).thenReturn(new EmbeddingModelDescriptor(
                "other-model", "v9", "other-model:v9", DIMENSIONS, 16, 6000));

        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.search("lantern", "semantic", null, null, 0, 10));

        assertThat(thrown)
                .isInstanceOf(SearchUnavailableException.class)
                .hasMessageContaining("temporarily unavailable");
        assertThat(thrown.getCause())
                .isInstanceOf(SearchUnavailableException.class)
                .hasMessageContaining("identity");

        verify(provider, never()).embed(anyString());
    }

    @Test
    void hybridModeFallsBackToSemanticWhenLexicalRetrievalFails() {
        when(semantic.search(any(float[].class), eq(MODEL), eq(VERSION), eq(DIMENSIONS),
                eq(true), isNull(), eq(50)))
                .thenReturn(List.of(new SearchCandidate(A, 1, 0.70)));
        when(lexical.search(eq("lantern"), eq(true), isNull(), eq(50)))
                .thenThrow(new DataAccessResourceFailureException("database down"));

        SearchResponse response = service.search("lantern", "hybrid", null, null, 0, 10);

        assertThat(response.degraded()).isTrue();
        assertThat(response.notice()).contains("Lexical ranking is temporarily unavailable");
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().getFirst().signals().semantic()).isTrue();
    }

    @Test
    void hybridModeFailsWhenBothRetrieversFail() {
        when(provider.embed(anyString()))
                .thenThrow(new EmbeddingProviderException("ollama is down"));
        when(lexical.search(anyString(), anyBoolean(), isNull(), eq(50)))
                .thenThrow(new DataAccessResourceFailureException("database down"));

        assertThatThrownBy(() -> service.search("lantern", "hybrid", null, null, 0, 10))
                .isInstanceOf(SearchUnavailableException.class)
                .hasMessageContaining("temporarily unavailable");
    }

    @Test
    void paginatesTheFusedCandidateSet() {
        when(semantic.search(any(float[].class), eq(MODEL), eq(VERSION), eq(DIMENSIONS),
                eq(true), isNull(), eq(50)))
                .thenReturn(List.of(
                        new SearchCandidate(A, 1, 0.9),
                        new SearchCandidate(B, 2, 0.8),
                        new SearchCandidate(C, 3, 0.7)));

        SearchResponse response = service.search("query", "semantic", null, null, 1, 1);

        assertThat(response.totalElements()).isEqualTo(3);
        assertThat(response.totalPages()).isEqualTo(3);
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().getFirst().rank()).isEqualTo(2);
        assertThat(response.content().getFirst().item().id()).isEqualTo(B);
    }

    @Test
    void emptyResultsAreNotAnError() {
        when(semantic.search(any(float[].class), anyString(), anyString(), eq(DIMENSIONS),
                eq(true), isNull(), eq(50)))
                .thenReturn(List.of());
        when(lexical.search(anyString(), eq(true), isNull(), eq(50)))
                .thenReturn(List.of());

        SearchResponse response = service.search("nothing matches", "hybrid", null, null, 0, 10);

        assertThat(response.content()).isEmpty();
        assertThat(response.totalElements()).isZero();
        assertThat(response.totalPages()).isZero();
        assertThat(response.degraded()).isFalse();
        verifyNoInteractions(catalog);
    }

    @Test
    void inactiveItemsAreIncludedOnlyWhenExplicitlyRequested() {
        when(semantic.search(any(float[].class), anyString(), anyString(), eq(DIMENSIONS),
                eq(false), isNull(), eq(50)))
                .thenReturn(List.of(new SearchCandidate(A, 1, 0.9)));
        when(lexical.search(anyString(), eq(false), isNull(), eq(50)))
                .thenReturn(List.of());

        SearchResponse response = service.search("lantern", "hybrid", null, false, 0, 10);

        assertThat(response.content()).hasSize(1);
        verify(semantic).search(any(float[].class), eq(MODEL), eq(VERSION), eq(DIMENSIONS),
                eq(false), isNull(), eq(50));
        verify(lexical).search("lantern", false, null, 50);
    }

    @Test
    void rejectsBlankAndOversizedQueries() {
        assertThatThrownBy(() -> service.search("   ", "hybrid", null, null, 0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("q must not be blank");

        String tooLong = "x".repeat(201);
        assertThatThrownBy(() -> service.search(tooLong, "hybrid", null, null, 0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most 200");
    }

    @Test
    void rejectsUnknownModeAndInvalidPaging() {
        assertThatThrownBy(() -> service.search("lantern", "fuzzy", null, null, 0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported search mode");

        assertThatThrownBy(() -> service.search("lantern", "hybrid", null, null, -1, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page");

        assertThatThrownBy(() -> service.search("lantern", "hybrid", null, null, 0, 51))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most 50");

        assertThatThrownBy(() -> service.search("lantern", "hybrid", null, null, 0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 1");
    }

    @Test
    void malformedProviderVectorsAreRejected() {
        when(provider.embed(anyString())).thenReturn(new float[10]);

        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.search("lantern", "semantic", null, null, 0, 10));

        assertThat(thrown)
                .isInstanceOf(SearchUnavailableException.class)
                .hasMessageContaining("temporarily unavailable");
        assertThat(thrown.getCause())
                .isInstanceOf(SearchUnavailableException.class)
                .hasMessageContaining("dimension");
    }

    private static CatalogItem item(UUID id, String title) {
        Category category = mock(Category.class);
        when(category.getId()).thenReturn(
                UUID.fromString("10000000-0000-4000-8000-000000000001"));
        when(category.getSlug()).thenReturn("movies");
        when(category.getName()).thenReturn("Movies");

        CatalogItem item = mock(CatalogItem.class);
        when(item.getId()).thenReturn(id);
        when(item.getTitle()).thenReturn(title);
        when(item.getCategory()).thenReturn(category);
        when(item.getReleaseYear()).thenReturn(2024);
        when(item.isActive()).thenReturn(true);
        when(item.getTags()).thenReturn(Set.of("drama"));
        when(item.getCreatedAt()).thenReturn(Instant.parse("2026-12-13T00:00:00Z"));
        when(item.getUpdatedAt()).thenReturn(Instant.parse("2026-12-13T00:00:00Z"));
        return item;
    }
}

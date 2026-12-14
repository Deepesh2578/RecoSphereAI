package com.recosherai.recommendation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.domain.Category;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.repository.CategoryRepository;
import com.recosherai.catalog.service.CatalogNotFoundException;
import com.recosherai.embedding.EmbeddingTestFixtures;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.recommendation.RecommendationTestFixtures;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.config.RecommendationProperties;
import com.recosherai.recommendation.domain.CandidateRow;
import com.recosherai.recommendation.persistence.CandidateQuery;
import com.recosherai.recommendation.persistence.RecommendationCandidateRepository;

class RecommendationServiceTest {

    private static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-4000-8000-00000000000b");
    private static final String MODEL = EmbeddingTestFixtures.MODEL;
    private static final String VERSION = EmbeddingTestFixtures.MODEL_VERSION;
    private static final int DIMENSIONS = EmbeddingTestFixtures.DIMENSIONS;

    private RecommendationCandidateRepository candidates;
    private CatalogItemRepository catalog;
    private CategoryRepository categories;
    private EmbeddingProvider provider;
    private EmbeddingProperties embeddingProperties;
    private RecommendationProperties properties;
    private RecommendationService service;
    private Map<UUID, CatalogItem> items;
    private List<Category> categoryRows;

    @BeforeEach
    void setUp() {
        candidates = mock(RecommendationCandidateRepository.class);
        catalog = mock(CatalogItemRepository.class);
        categories = mock(CategoryRepository.class);
        provider = mock(EmbeddingProvider.class);
        embeddingProperties = EmbeddingTestFixtures.properties(8, 0);
        properties = RecommendationTestFixtures.properties();
        service = new RecommendationService(
                candidates, catalog, categories, provider, embeddingProperties, properties);

        categoryRows = List.of(category("movies", "Movies"), category("documentaries", "Documentaries"));
        when(categories.findAll()).thenReturn(categoryRows);
        when(provider.descriptor()).thenReturn(new EmbeddingModelDescriptor(
                MODEL, VERSION, MODEL + ":" + VERSION, DIMENSIONS, 16, 6000));
        when(provider.embed(any())).thenReturn(EmbeddingTestFixtures.vector(0.1f));

        items = new LinkedHashMap<>();
        items.put(A, item(A, "Lantern Harbor", categoryRows.getFirst()));
        items.put(B, item(B, "Mapping the Deep", categoryRows.get(1)));
        when(catalog.findAllWithDetailsByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<UUID> ids = invocation.getArgument(0);
            return ids.stream().map(items::get).filter(java.util.Objects::nonNull).toList();
        });
        when(catalog.findById(A)).thenReturn(Optional.of(items.get(A)));
        when(candidates.findVectors(anyCollection(), any(), any(), anyInt()))
                .thenReturn(Map.of(A, EmbeddingTestFixtures.vector(0.1f)));
    }

    @Test
    void similarReturnsTheSourceRelativeEvidenceAndGroundedReason() {
        when(candidates.findVector(A, MODEL, VERSION, DIMENSIONS))
                .thenReturn(Optional.of(EmbeddingTestFixtures.vector(0.1f)));
        when(candidates.findCandidates(any())).thenReturn(List.of(
                row(B, "documentaries", 0.78, null, null, A)));

        RecommendationResponse response = service.similar(A, null, 10, false);

        assertThat(response.strategy()).isEqualTo("similar");
        assertThat(response.personalized()).isFalse();
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().getFirst().item().id()).isEqualTo(B);
        assertThat(response.content().getFirst().reasons().getFirst())
                .contains("Similar to “Lantern Harbor”").contains("0.780");
        assertThat(response.applied().sourceItemId()).isEqualTo(A);
    }

    @Test
    void similarWithoutASourceEmbeddingReturnsAnExplicitEmptyEnvelope() {
        when(candidates.findVector(A, MODEL, VERSION, DIMENSIONS)).thenReturn(Optional.empty());

        RecommendationResponse response = service.similar(A, null, 5, false);

        assertThat(response.content()).isEmpty();
        assertThat(response.notice()).contains("no compatible READY embedding");
        assertThat(response.totalElements()).isZero();
        verify(candidates, never()).findCandidates(any());
        verify(provider, never()).embed(any());
    }

    @Test
    void unknownSourceItemIsRejected() {
        when(catalog.findById(B)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.similar(B, null, 5, false))
                .isInstanceOf(CatalogNotFoundException.class);
    }

    @Test
    void emptyRequestUsesDisclosureLabelledDiscovery() {
        when(candidates.findDiscoveryCandidates(any(), any(), anyInt(), eq(true), any(), anyInt()))
                .thenReturn(List.of(row(A, "movies", null, null, null, null)));

        RecommendationResponse response = service.recommend(null);

        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.personalized()).isFalse();
        assertThat(response.fallback()).isFalse();
        assertThat(response.notice()).contains("catalog categories");
        assertThat(response.content().getFirst().score()).isNull();
        assertThat(response.content().getFirst().signals().discovery()).isTrue();
    }

    @Test
    void aResultCategoryFilterAloneUsesFilteredDiscovery() {
        when(candidates.findDiscoveryCandidates(
                any(), any(), anyInt(), eq(true), eq("movies"), anyInt()))
                .thenReturn(List.of(row(A, "movies", null, null, null, null)));

        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), null, "movies", 5, false));

        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.personalized()).isFalse();
        assertThat(response.fallback()).isFalse();
        assertThat(response.applied().category()).isEqualTo("movies");
        verify(candidates).findDiscoveryCandidates(
                any(), any(), anyInt(), eq(true), eq("movies"), anyInt());
    }

    @Test
    void positiveItemWithoutACompatibleEmbeddingFallsBackToDiscovery() {
        when(candidates.findVectors(anyCollection(), any(), any(), anyInt()))
                .thenReturn(Map.of());
        when(candidates.findDiscoveryCandidates(any(), any(), anyInt(), eq(true), any(), anyInt()))
                .thenReturn(List.of(row(A, "movies", null, null, null, null)));

        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(A), List.of(), List.of(), null, null, 10, false));

        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.fallback()).isTrue();
        assertThat(response.applied().positiveItemIds()).containsExactly(A);
        assertThat(response.notice()).contains("no compatible READY embeddings");
    }

    @Test
    void textPreferenceIsEmbeddedOnceAndNeverPersisted() {
        when(provider.descriptor()).thenReturn(new EmbeddingModelDescriptor(
                MODEL, VERSION, MODEL + ":" + VERSION, DIMENSIONS, 16, 6000));
        when(candidates.findCandidates(any())).thenReturn(List.of(
                row(A, "movies", null, 0.75, null, null)));

        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), "  coastal   mystery ", null, 5, false));

        verify(provider, times(1)).embed("coastal mystery");
        ArgumentCaptor<CandidateQuery> query = ArgumentCaptor.forClass(CandidateQuery.class);
        verify(candidates).findCandidates(query.capture());
        assertThat(query.getValue().textVector()).isNotNull();
        assertThat(query.getValue().activeOnly()).isTrue();
        assertThat(response.content().getFirst().reasons().getFirst())
                .contains("declared text preference");
    }

    @Test
    void providerIdentityMismatchFailsInsteadOfReturningEmptyResults() {
        when(provider.descriptor()).thenReturn(new EmbeddingModelDescriptor(
                "other-model", VERSION, "other-model:" + VERSION, DIMENSIONS, 16, 6000));

        assertThatThrownBy(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), "coastal mystery", null, 5, false)))
                .isInstanceOf(RecommendationUnavailableException.class)
                .hasMessageContaining("identity");
    }

    @Test
    void categoryOnlyPreferencesRestrictCandidateGenerationToThoseCategories() {
        when(candidates.findCandidates(any())).thenReturn(List.of(
                row(A, "movies", null, null, null, null)));

        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of("Movies"), null, null, 5, false));

        ArgumentCaptor<CandidateQuery> query = ArgumentCaptor.forClass(CandidateQuery.class);
        verify(candidates).findCandidates(query.capture());
        assertThat(query.getValue().restrictToPreferredCategories()).isTrue();
        assertThat(query.getValue().preferredCategories()).containsExactly("movies");
        assertThat(response.strategy()).isEqualTo("preferences");
        assertThat(response.content().getFirst().reasons().getFirst())
                .contains("Matches preferred category “Movies”");
    }

    @Test
    void negativeOnlyRequestFallsBackToDiscoveryAndFiltersTheNegativeItem() {
        when(candidates.findDiscoveryCandidates(any(), any(), anyInt(), eq(true), any(), anyInt()))
                .thenReturn(List.of(
                        row(A, "movies", null, null, null, null),
                        row(B, "documentaries", null, null, null, null)));

        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(), List.of(B), List.of(), null, null, 10, false));

        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.fallback()).isTrue();
        assertThat(response.content()).extracting(item -> item.item().id()).containsExactly(A);
        assertThat(response.notice()).contains("negative preferences excluded");
    }

    @Test
    void unknownPositiveItemIsRejected() {
        when(catalog.findAllWithDetailsByIdIn(anyCollection())).thenReturn(List.of());

        assertThatThrownBy(() -> service.recommend(new RecommendationRequest(
                List.of(A), List.of(), List.of(), null, null, 5, false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown positive item id");
    }

    @Test
    void anItemCannotBeBothPositiveAndNegative() {
        assertThatThrownBy(() -> service.recommend(new RecommendationRequest(
                List.of(A), List.of(A), List.of(), null, null, 5, false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("both a positive and a negative");
    }

    @Test
    void boundsAndUnknownCategoriesAreRejected() {
        assertThatThrownBy(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), null, null, 51, false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limit must be at most 50");

        assertThatThrownBy(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), "x".repeat(501), null, 5, false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("textPreference must be at most 500");

        assertThatThrownBy(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of("unknown"), null, null, 5, false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown category slug");
    }

    @Test
    void diversityUsesMmrAndPreservesTheRelevanceOrderWhenDisabled() {
        when(candidates.findVector(A, MODEL, VERSION, DIMENSIONS))
                .thenReturn(Optional.of(EmbeddingTestFixtures.vector(0.1f)));
        when(candidates.findVectors(anyCollection(), any(), any(), anyInt()))
                .thenReturn(Map.of(
                        A, new float[]{1f, 0f},
                        B, new float[]{0f, 1f}));
        when(candidates.findCandidates(any())).thenReturn(List.of(
                row(B, "documentaries", 0.90, null, null, A),
                row(A, "movies", 0.80, null, null, A)));

        RecommendationResponse diverse = service.similar(A, null, 2, true);
        RecommendationResponse plain = service.similar(A, null, 2, false);

        assertThat(diverse.diversityApplied()).isTrue();
        assertThat(diverse.diversityMethod()).isEqualTo("mmr");
        assertThat(plain.diversityApplied()).isFalse();
        assertThat(plain.diversityMethod()).isEqualTo("none");
    }

    private static CandidateRow row(
            UUID id,
            String category,
            Double positive,
            Double text,
            Double negative,
            UUID bestPositive) {
        return new CandidateRow(
                id, "Item " + id, category, 2024,
                positive, text, negative, bestPositive, null);
    }

    private static Category category(String slug, String name) {
        Category category = newCategory();
        ReflectionTestUtils.setField(category, "id", UUID.randomUUID());
        category.setSlug(slug);
        category.setName(name);
        return category;
    }

    private static Category newCategory() {
        try {
            var constructor = Category.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static CatalogItem item(UUID id, String title, Category category) {
        CatalogItem item = new CatalogItem();
        ReflectionTestUtils.setField(item, "id", id);
        item.setTitle(title);
        item.setCategory(category);
        item.setReleaseYear(2024);
        item.setActive(true);
        ReflectionTestUtils.setField(item, "createdAt", Instant.now());
        ReflectionTestUtils.setField(item, "updatedAt", Instant.now());
        return item;
    }
}

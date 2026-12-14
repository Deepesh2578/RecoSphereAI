package com.recosherai.recommendation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

import com.recosherai.catalog.api.CatalogItemSummary;
import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.domain.Category;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.embedding.EmbeddingTestFixtures;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.identity.persistence.FeedbackRepository;
import com.recosherai.identity.persistence.PositiveSeed;
import com.recosherai.recommendation.RecommendationTestFixtures;
import com.recosherai.recommendation.api.RecommendationApplied;
import com.recosherai.recommendation.api.RecommendationItem;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.api.RecommendationSignals;
import com.recosherai.recommendation.config.CollaborativeProperties;
import com.recosherai.recommendation.config.HybridProperties;
import com.recosherai.recommendation.config.RecommendationProperties;
import com.recosherai.recommendation.domain.CandidateSource;
import com.recosherai.recommendation.persistence.CollaborativeCandidateRepository;
import com.recosherai.recommendation.persistence.CollaborativeCandidateRow;
import com.recosherai.recommendation.persistence.RecommendationCandidateRepository;

class HybridRecommendationServiceTest {

    private static final UUID USER = uuid("50000000-0000-4000-8000-000000000000");
    private static final UUID SEED_A = uuid("20000000-0000-4000-8000-000000000001");
    private static final UUID SEED_B = uuid("20000000-0000-4000-8000-000000000002");
    private static final UUID CANDIDATE = uuid("20000000-0000-4000-8000-000000000003");
    private static final UUID CONTENT_ONLY = uuid("20000000-0000-4000-8000-000000000004");
    private static final UUID DISLIKED = uuid("20000000-0000-4000-8000-000000000005");

    private final RecommendationService content = mock(RecommendationService.class);
    private final CollaborativeCandidateRepository collaborative =
            mock(CollaborativeCandidateRepository.class);
    private final RecommendationCandidateRepository candidateRepository =
            mock(RecommendationCandidateRepository.class);
    private final CatalogItemRepository catalogItems = mock(CatalogItemRepository.class);
    private final FeedbackRepository feedback = mock(FeedbackRepository.class);

    private final RecommendationProperties recommendationProperties =
            RecommendationTestFixtures.properties();
    private final CollaborativeProperties collaborativeProperties =
            new CollaborativeProperties(2, 2, 0.50, 0.05, 1.0, 50_000, 2, 100);
    private final HybridProperties hybridProperties = new HybridProperties(0.65, 0.35);
    private final EmbeddingProperties embeddingProperties =
            EmbeddingTestFixtures.properties(8, 0);

    private HybridRecommendationService service;

    @BeforeEach
    void setUp() {
        service = new HybridRecommendationService(
                content,
                collaborative,
                candidateRepository,
                catalogItems,
                feedback,
                recommendationProperties,
                collaborativeProperties,
                hybridProperties,
                embeddingProperties);
        when(feedback.countPositiveFeedback()).thenReturn(0L);
        CatalogItem candidateItem = item(CANDIDATE, "Candidate");
        CatalogItem contentOnlyItem = item(CONTENT_ONLY, "Content Only");
        when(catalogItems.findAllWithDetailsByIdIn(anyCollection()))
                .thenReturn(List.of(candidateItem, contentOnlyItem));
        when(candidateRepository.findVectors(anyCollection(), any(), any(), anyInt()))
                .thenReturn(Map.of());
    }

    @Test
    void noSeedsFallsBackToContentWithAnHonestReason() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(discoveryResponse());

        RecommendationResponse response = service.recommend(
                USER, request(), List.of(), List.of());

        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.collaborative().applied()).isFalse();
        assertThat(response.collaborative().reason()).isEqualTo("no_positive_seeds");
        verifyNoInteractions(collaborative);
    }

    @Test
    void oneSeedIsNotEnoughForCollaborativeEvidence() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(discoveryResponse());

        RecommendationResponse response = service.recommend(
                USER, request(), List.of(new PositiveSeed(SEED_A, true, false)), List.of());

        assertThat(response.collaborative().reason()).isEqualTo("insufficient_seeds");
        verifyNoInteractions(collaborative);
    }

    @Test
    void excessiveFeedbackVolumeIsBoundedBeforeTheSelfJoin() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(discoveryResponse());
        when(feedback.countPositiveFeedback()).thenReturn(50_001L);

        RecommendationResponse response = service.recommend(
                USER, request(), seeds(), List.of());

        assertThat(response.collaborative().reason()).isEqualTo("feedback_volume_limit");
        verifyNoInteractions(collaborative);
    }

    @Test
    void queryTimeoutFallsBackWithoutFailingTheRequest() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(discoveryResponse());
        when(collaborative.findCandidates(
                any(), anyList(), anyCollection(), anyDouble(), anyInt(), anyInt(), anyInt()))
                .thenThrow(new QueryTimeoutException("timeout"));

        RecommendationResponse response = service.recommend(
                USER, request(), seeds(), List.of());

        assertThat(response.collaborative().reason()).isEqualTo("query_timeout");
        assertThat(response.strategy()).isEqualTo("discovery");
    }

    @Test
    void unsupportedNeighborsFallBackToTheContentResponse() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(preferencesResponse());
        when(collaborative.findCandidates(
                any(), anyList(), anyCollection(), anyDouble(), anyInt(), anyInt(), anyInt()))
                .thenReturn(List.of());

        RecommendationResponse response = service.recommend(
                USER, request(), seeds(), List.of());

        assertThat(response.collaborative().reason()).isEqualTo("no_supported_neighbors");
        assertThat(response.strategy()).isEqualTo("preferences");
        assertThat(response.content()).hasSize(2);
    }

    @Test
    void collaborativeOnlyEvidenceProducesACollaborativeResponse() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(discoveryResponse());
        when(collaborative.findCandidates(
                any(), anyList(), anyCollection(), anyDouble(), anyInt(), anyInt(), anyInt()))
                .thenReturn(List.of(new CollaborativeCandidateRow(CANDIDATE, 0.80, 3)));

        RecommendationResponse response = service.recommend(
                USER, request(), seeds(), List.of());

        assertThat(response.strategy()).isEqualTo("collaborative");
        assertThat(response.personalized()).isTrue();
        assertThat(response.collaborative().applied()).isTrue();
        assertThat(response.collaborative().reason()).isNull();
        assertThat(response.content()).extracting(item -> item.item().id())
                .containsExactly(CANDIDATE);
        RecommendationItem item = response.content().getFirst();
        assertThat(item.signals().collaborativeApplied()).isTrue();
        assertThat(item.signals().contentScore()).isNull();
        assertThat(item.signals().collaborativeScore()).isNotNull();
        assertThat(item.signals().sources()).contains("collaborative");
        assertThat(item.reasons()).anyMatch(reason -> reason.contains("other users"));
    }

    @Test
    void bothSignalsAreBlendedAndContentFallbackBehaviourIsPreserved() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(preferencesResponse());
        when(collaborative.findCandidates(
                any(), anyList(), anyCollection(), anyDouble(), anyInt(), anyInt(), anyInt()))
                .thenReturn(List.of(new CollaborativeCandidateRow(CANDIDATE, 0.80, 3)));

        RecommendationResponse response = service.recommend(
                USER, request(), seeds(), List.of());

        assertThat(response.strategy()).isEqualTo("hybrid");
        assertThat(response.collaborative().applied()).isTrue();
        RecommendationItem candidate = response.content().stream()
                .filter(item -> item.item().id().equals(CANDIDATE))
                .findFirst()
                .orElseThrow();
        assertThat(candidate.signals().contentScore()).isEqualTo(0.6);
        assertThat(candidate.signals().collaborativeApplied()).isTrue();
        assertThat(candidate.signals().sources())
                .contains("collaborative", "positive_item");
        assertThat(candidate.reasons())
                .anyMatch(reason -> reason.contains("Combined content and collaborative"));
    }

    @Test
    void contentOnlyCandidatesKeepTheirOriginalScoreWhenCollaborativeIsAbsent() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(preferencesResponse());
        when(collaborative.findCandidates(
                any(), anyList(), anyCollection(), anyDouble(), anyInt(), anyInt(), anyInt()))
                .thenReturn(List.of(new CollaborativeCandidateRow(CANDIDATE, 0.80, 3)));

        RecommendationResponse response = service.recommend(
                USER, request(), seeds(), List.of());

        RecommendationItem contentOnly = response.content().stream()
                .filter(item -> item.item().id().equals(CONTENT_ONLY))
                .findFirst()
                .orElseThrow();
        assertThat(contentOnly.signals().collaborativeApplied()).isFalse();
        assertThat(contentOnly.signals().contentScore()).isEqualTo(0.9);
        assertThat(contentOnly.score()).isEqualTo(0.9);
    }

    @Test
    void negativeSimilarityCanSuppressEveryCollaborativeCandidate() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(discoveryResponse());
        when(collaborative.findCandidates(
                any(), anyList(), anyCollection(), anyDouble(), anyInt(), anyInt(), anyInt()))
                .thenReturn(List.of(new CollaborativeCandidateRow(CANDIDATE, 0.80, 3)));
        when(candidateRepository.findVectors(anyCollection(), any(), any(), anyInt()))
                .thenReturn(Map.of(CANDIDATE, unit(1), DISLIKED, unit(1)));

        RecommendationResponse response = service.recommend(
                USER,
                request(List.of(DISLIKED)),
                seeds(),
                List.of());

        assertThat(response.collaborative().reason()).isEqualTo("all_suppressed");
        assertThat(response.notice()).contains("suppressed");
        assertThat(response.collaborative().applied()).isFalse();
    }

    @Test
    void requestedLimitBoundsTheReturnedPage() {
        when(content.recommend(any(RecommendationRequest.class), anyCollection()))
                .thenReturn(discoveryResponse());
        when(collaborative.findCandidates(
                any(), anyList(), anyCollection(), anyDouble(), anyInt(), anyInt(), anyInt()))
                .thenReturn(List.of(
                        new CollaborativeCandidateRow(CANDIDATE, 0.80, 3),
                        new CollaborativeCandidateRow(CONTENT_ONLY, 0.70, 2)));

        RecommendationResponse response = service.recommend(
                USER,
                new RecommendationRequest(List.of(SEED_A, SEED_B), List.of(), List.of(),
                        null, null, 1, false),
                seeds(),
                List.of());

        assertThat(response.content()).hasSize(1);
        assertThat(response.limit()).isEqualTo(1);
    }

    private RecommendationRequest request() {
        return request(List.of());
    }

    private RecommendationRequest request(List<UUID> negative) {
        return new RecommendationRequest(
                List.of(SEED_A, SEED_B), negative, List.of(), null, null, 10, false);
    }

    private List<PositiveSeed> seeds() {
        return List.of(
                new PositiveSeed(SEED_A, true, false),
                new PositiveSeed(SEED_B, true, false));
    }

    private RecommendationResponse preferencesResponse() {
        return new RecommendationResponse(
                "preferences",
                true,
                false,
                null,
                applied(),
                List.of(
                        recommendationItem(CANDIDATE, "Candidate", 0.6, "positive_item"),
                        recommendationItem(CONTENT_ONLY, "Content Only", 0.9, "text_preference")),
                10,
                2,
                false,
                "none");
    }

    private RecommendationResponse discoveryResponse() {
        return new RecommendationResponse(
                "discovery",
                false,
                false,
                "Catalog discovery.",
                applied(),
                List.of(),
                10,
                0,
                false,
                "none");
    }

    private RecommendationApplied applied() {
        return new RecommendationApplied(
                null, List.of(), List.of(), List.of(), null, null, false, 0);
    }

    private RecommendationItem recommendationItem(
            UUID id, String title, double score, String source) {
        return new RecommendationItem(
                summary(id, title),
                1,
                score,
                new RecommendationSignals(
                        "positive_item".equals(source) ? 0.8 : null,
                        "text_preference".equals(source) ? 0.9 : null,
                        null,
                        false,
                        List.of(source),
                        false,
                        false,
                        score,
                        null,
                        0,
                        false),
                List.of("Grounded content reason."));
    }

    private CatalogItem item(UUID id, String title) {
        Category category = mock(Category.class);
        when(category.getId()).thenReturn(uuid("10000000-0000-4000-8000-000000000001"));
        when(category.getSlug()).thenReturn("movies");
        when(category.getName()).thenReturn("Movies");
        CatalogItem item = mock(CatalogItem.class);
        when(item.getId()).thenReturn(id);
        when(item.getTitle()).thenReturn(title);
        when(item.getCategory()).thenReturn(category);
        when(item.getReleaseYear()).thenReturn(2024);
        when(item.isActive()).thenReturn(true);
        when(item.getTags()).thenReturn(java.util.Set.of("tag"));
        when(item.getCreatedAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
        when(item.getUpdatedAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
        return item;
    }

    private CatalogItemSummary summary(UUID id, String title) {
        return new CatalogItemSummary(
                id,
                title,
                uuid("10000000-0000-4000-8000-000000000001"),
                "movies",
                "Movies",
                2024,
                true,
                List.of("tag"),
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T00:00:00Z"));
    }

    private static float[] unit(int index) {
        float[] vector = new float[768];
        vector[index] = 1f;
        return vector;
    }

    private static UUID uuid(String value) {
        return UUID.fromString(value);
    }
}

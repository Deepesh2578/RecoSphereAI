package com.recosherai.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.repository.CategoryRepository;
import com.recosherai.common.api.ApiExceptionHandler;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.recommendation.api.RecommendationController;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.config.RecommendationProperties;
import com.recosherai.recommendation.service.RecommendationService;
import com.recosherai.search.api.SearchResponse;
import com.recosherai.search.config.SearchProperties;
import com.recosherai.search.persistence.LexicalSearchRepository;
import com.recosherai.search.persistence.SemanticSearchRepository;
import com.recosherai.search.service.SearchService;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class RecommendationIntegrationTest {

    private static final String MODEL = "nomic-embed-text";
    private static final String VERSION = "v1.5";
    private static final int DIMENSIONS = 768;

    private static final UUID GAMES = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID DOCS = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID SERIES = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID BOOKS = UUID.fromString("10000000-0000-4000-8000-000000000004");
    private static final UUID AUDIO = UUID.fromString("10000000-0000-4000-8000-000000000005");
    private static final UUID MOVIES = UUID.fromString("10000000-0000-4000-8000-000000000006");

    private static final UUID LANTERN = UUID.fromString("20000000-0000-4000-8000-000000000001");
    private static final UUID DEEP = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final UUID COPY = UUID.fromString("20000000-0000-4000-8000-000000000003");
    private static final UUID MACHINES = UUID.fromString("20000000-0000-4000-8000-000000000004");
    private static final UUID SPARE = UUID.fromString("20000000-0000-4000-8000-000000000005");
    private static final UUID HIDDEN = UUID.fromString("20000000-0000-4000-8000-000000000006");
    private static final UUID FAILED = UUID.fromString("20000000-0000-4000-8000-000000000007");
    private static final UUID UNEMBEDDED = UUID.fromString("20000000-0000-4000-8000-000000000008");
    private static final UUID FOREIGN = UUID.fromString("20000000-0000-4000-8000-000000000009");
    private static final UUID WRONG_DIMS = UUID.fromString("20000000-0000-4000-8000-00000000000a");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_recommendation")
            .withUsername("recosphere")
            .withPassword("test-password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CatalogItemRepository catalogItems;

    @Autowired
    private CategoryRepository categories;

    @Autowired
    private EmbeddingProperties embeddingProperties;

    @Autowired
    private RecommendationProperties recommendationProperties;

    @Autowired
    private SemanticSearchRepository semanticRepository;

    @Autowired
    private LexicalSearchRepository lexicalRepository;

    @Autowired
    private SearchProperties searchProperties;

    private TestProvider provider;
    private RecommendationService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        seedCatalog();
        provider = new TestProvider();
        service = new RecommendationService(
                new com.recosherai.recommendation.persistence.JdbcRecommendationCandidateRepository(jdbc),
                catalogItems,
                categories,
                provider,
                embeddingProperties,
                recommendationProperties);
        mockMvc = mockMvc(service);
    }

    @Test
    void similarItemsExcludeTheSourceInactiveAndIncompatibleEmbeddings() {
        RecommendationResponse response = service.similar(LANTERN, null, 10, false);

        assertThat(response.strategy()).isEqualTo("similar");
        assertThat(response.content()).extracting(item -> item.item().id())
                .containsExactly(DEEP, COPY);
        assertThat(response.content())
                .noneMatch(item -> item.item().id().equals(LANTERN))
                .noneMatch(item -> item.item().id().equals(HIDDEN))
                .noneMatch(item -> item.item().id().equals(FAILED))
                .noneMatch(item -> item.item().id().equals(UNEMBEDDED))
                .noneMatch(item -> item.item().id().equals(FOREIGN))
                .noneMatch(item -> item.item().id().equals(WRONG_DIMS));
        assertThat(response.content().getFirst().reasons().getFirst())
                .contains("Similar to “Lantern Harbor”").contains("0.800");
        assertThat(response.applied().sourceItemId()).isEqualTo(LANTERN);
    }

    @Test
    void similarItemsSupportCategoryFilteringAndMissingSourceEmbeddings() {
        RecommendationResponse filtered = service.similar(LANTERN, "documentaries", 10, false);
        assertThat(filtered.content()).extracting(item -> item.item().id())
                .containsExactly(DEEP, COPY);

        RecommendationResponse missing = service.similar(UNEMBEDDED, null, 10, false);
        assertThat(missing.content()).isEmpty();
        assertThat(missing.notice()).contains("no compatible READY embedding");
    }

    @Test
    void preferenceRecommendationsUsePositiveTextAndCategorySignals() {
        RecommendationResponse positive = service.recommend(new RecommendationRequest(
                List.of(LANTERN), List.of(), List.of(), null, null, 10, false));
        assertThat(positive.content()).extracting(item -> item.item().id())
                .containsExactly(DEEP, COPY);
        assertThat(positive.personalized()).isTrue();
        assertThat(positive.content().getFirst().signals().sources())
                .contains("positive_item");

        RecommendationResponse text = service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), "ocean", null, 10, false));
        assertThat(text.content()).extracting(item -> item.item().id())
                .containsExactlyInAnyOrder(DEEP, COPY, LANTERN);
        assertThat(text.content().getFirst().reasons())
                .anyMatch(reason -> reason.contains("declared text preference"));

        RecommendationResponse category = service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of("games"), null, null, 10, false));
        assertThat(category.content()).extracting(item -> item.item().id())
                .containsExactly(SPARE, LANTERN);
        assertThat(category.content().getFirst().reasons().getFirst())
                .contains("Matches preferred category “Games”");
    }

    @Test
    void unrelatedTextPreferenceReturnsFewerResultsInsteadOfWeakCandidates() {
        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), "quantum welding for satellites", null, 10, false));

        assertThat(response.content()).isEmpty();
        assertThat(response.notice()).contains("relevance threshold");
        assertThat(response.fallback()).isFalse();
    }

    @Test
    void negativePreferencesSuppressNearDuplicatesWithoutInflatingUnrelatedScores() {
        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(LANTERN), List.of(DEEP), List.of(), null, null, 10, false));

        assertThat(response.content()).isEmpty();
        assertThat(response.applied().negativeSuppressedCount()).isEqualTo(1);
        assertThat(response.notice()).contains("relevance threshold");
    }

    @Test
    void negativeOnlyRequestShowsDiscoveryWithoutTheNegativeItem() {
        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(), List.of(DEEP), List.of(), null, null, 10, false));

        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.fallback()).isTrue();
        assertThat(response.content()).extracting(item -> item.item().id())
                .doesNotContain(DEEP);
        assertThat(response.content()).hasSize(4);
    }

    @Test
    void discoveryIsDeterministicCategoryBalancedAndNonPersonalized() {
        RecommendationResponse response = service.discovery(null, 10, null, false,
                new com.recosherai.recommendation.api.RecommendationApplied(
                        null, List.of(), List.of(), List.of(), null, null, false, 0));

        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.personalized()).isFalse();
        assertThat(response.content()).hasSize(5);
        assertThat(response.content()).extracting(item -> item.item().id())
                .containsExactly(DEEP, SPARE, MACHINES, COPY, LANTERN);
        assertThat(response.content()).allSatisfy(item -> {
            assertThat(item.score()).isNull();
            assertThat(item.signals().discovery()).isTrue();
            assertThat(item.reasons().getFirst()).contains("Catalog discovery");
        });

        RecommendationResponse limited = service.discovery(null, 2, null, false,
                new com.recosherai.recommendation.api.RecommendationApplied(
                        null, List.of(), List.of(), List.of(), null, null, false, 0));
        assertThat(limited.content()).hasSize(2);
        assertThat(limited.totalElements()).isEqualTo(5);
    }

    @Test
    void httpEndpointsExposeTheSharedEnvelopeAndGroundedReasons() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations/similar/{id}", LANTERN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("similar"))
                .andExpect(jsonPath("$.content[0].item.title").value("Mapping the Deep"))
                .andExpect(jsonPath("$.content[0].signals.positiveSimilarity").value(0.8))
                .andExpect(jsonPath("$.content[0].reasons[0]").isNotEmpty());

        mockMvc.perform(post("/api/v1/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryPreferences":["games"],"limit":5}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("preferences"))
                .andExpect(jsonPath("$.content[0].item.categorySlug").value("games"));

        mockMvc.perform(get("/api/v1/recommendations/discover"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.personalized").value(false))
                .andExpect(jsonPath("$.notice").isNotEmpty());
    }

    @Test
    void httpEndpointRejectsUnknownCategoriesAndBoundsLimits() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations/discover").param("category", "unknown"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/recommendations/similar/{id}", LANTERN)
                        .param("limit", "51"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void existingSearchStillWorksAgainstTheSameStore() {
        SearchService search = new SearchService(
                semanticRepository,
                lexicalRepository,
                catalogItems,
                provider,
                embeddingProperties,
                searchProperties);

        SearchResponse response = search.search("lantern", "semantic", null, null, 0, 10);

        assertThat(response.content()).isNotEmpty();
        assertThat(response.content().getFirst().item().id()).isEqualTo(LANTERN);
        assertThat(response.content()).noneMatch(item -> item.item().id().equals(HIDDEN));
    }

    private MockMvc mockMvc(RecommendationService recommendationService) {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        return MockMvcBuilders
                .standaloneSetup(new RecommendationController(recommendationService))
                .setControllerAdvice(new ApiExceptionHandler())
                .setValidator(validator)
                .build();
    }

    private void seedCatalog() {
        insertCategory(GAMES, "games", "Games");
        insertCategory(DOCS, "documentaries", "Documentaries");
        insertCategory(SERIES, "series", "Series");
        insertCategory(BOOKS, "books", "Books");
        insertCategory(AUDIO, "audio", "Audio");
        insertCategory(MOVIES, "movies", "Movies");

        insertItem(LANTERN, "Lantern Harbor", GAMES, 2023, true);
        insertItem(DEEP, "Mapping the Deep", DOCS, 2022, true);
        insertItem(COPY, "Deep Copy", DOCS, 2021, true);
        insertItem(MACHINES, "Quiet Machines", SERIES, 2023, true);
        insertItem(SPARE, "Spare Signal", GAMES, 2024, true);
        insertItem(HIDDEN, "Hidden Archive", BOOKS, 2017, false);
        insertItem(FAILED, "Failed Signal", MOVIES, 2021, true);
        insertItem(UNEMBEDDED, "Unembedded Item", AUDIO, 2021, true);
        insertItem(FOREIGN, "Foreign Model", MOVIES, 2021, true);
        insertItem(WRONG_DIMS, "Wrong Dimensions", MOVIES, 2021, true);

        storeReady(LANTERN, MODEL, VERSION, DIMENSIONS, unitVector(0));
        storeReady(DEEP, MODEL, VERSION, DIMENSIONS, blendVector(0.8f, 0.6f));
        storeReady(COPY, MODEL, VERSION, DIMENSIONS, blendVector(0.8f, 0.6f));
        storeReady(MACHINES, MODEL, VERSION, DIMENSIONS, unitVector(1));
        storeReady(SPARE, MODEL, VERSION, DIMENSIONS, unitVector(2));
        storeReady(HIDDEN, MODEL, VERSION, DIMENSIONS, unitVector(0));
        storeFailed(FAILED);
        storeReady(FOREIGN, "other-model", "v1", DIMENSIONS, unitVector(0));
        storeReady(WRONG_DIMS, MODEL, VERSION, 3, new float[]{1f, 0f, 0f});
    }

    private void insertCategory(UUID id, String slug, String name) {
        jdbc.update("""
                INSERT INTO categories (id, slug, name, description)
                VALUES (?, ?, ?, NULL) ON CONFLICT (slug) DO NOTHING
                """, id, slug, name);
    }

    private void insertItem(UUID id, String title, UUID categoryId, int year, boolean active) {
        jdbc.update("""
                INSERT INTO catalog_items
                    (id, title, description, category_id, release_year, active)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING
                """, id, title, title + " description", categoryId, year, active);
    }

    private void storeReady(
            UUID id, String model, String version, int dimensions, float[] vector) {
        jdbc.update("""
                INSERT INTO catalog_item_embeddings
                    (catalog_item_id, model, model_version, dimensions,
                     content_hash, embedding, status, failure_reason)
                VALUES (?, ?, ?, ?, ?, CAST(? AS vector), 'READY', NULL)
                ON CONFLICT (catalog_item_id, model, model_version) DO UPDATE SET
                    dimensions = EXCLUDED.dimensions,
                    content_hash = EXCLUDED.content_hash,
                    embedding = EXCLUDED.embedding,
                    status = 'READY',
                    failure_reason = NULL,
                    updated_at = now()
                """, id, model, version, dimensions, "a".repeat(64), literal(vector));
    }

    private void storeFailed(UUID id) {
        jdbc.update("""
                INSERT INTO catalog_item_embeddings
                    (catalog_item_id, model, model_version, dimensions,
                     content_hash, embedding, status, failure_reason)
                VALUES (?, ?, ?, ?, NULL, NULL, 'FAILED', 'provider unavailable')
                ON CONFLICT (catalog_item_id, model, model_version) DO UPDATE SET
                    status = 'FAILED', embedding = NULL, content_hash = NULL,
                    failure_reason = 'provider unavailable', updated_at = now()
                """, id, MODEL, VERSION, DIMENSIONS);
    }

    private static String literal(float[] vector) {
        StringBuilder builder = new StringBuilder("[");
        for (int index = 0; index < vector.length; index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(vector[index]);
        }
        return builder.append(']').toString();
    }

    private static float[] unitVector(int index) {
        float[] vector = new float[DIMENSIONS];
        vector[index] = 1f;
        return vector;
    }

    private static float[] blendVector(float first, float second) {
        float[] vector = new float[DIMENSIONS];
        vector[0] = first;
        vector[1] = second;
        return vector;
    }

    private static final class TestProvider implements EmbeddingProvider {

        @Override
        public List<float[]> embedBatch(List<String> inputs) {
            return inputs.stream().map(this::embed).toList();
        }

        @Override
        public float[] embed(String input) {
            return switch (input) {
                case "ocean" -> blendVector(0.8f, 0.6f);
                case "lantern" -> unitVector(0);
                case "quantum welding for satellites" -> unitVector(20);
                default -> unitVector(21);
            };
        }

        @Override
        public EmbeddingModelDescriptor descriptor() {
            return new EmbeddingModelDescriptor(
                    MODEL, VERSION, MODEL + ":" + VERSION, DIMENSIONS, 16, 6000);
        }
    }
}

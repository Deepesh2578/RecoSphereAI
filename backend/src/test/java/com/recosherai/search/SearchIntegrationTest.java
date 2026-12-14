package com.recosherai.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
import com.recosherai.common.api.ApiExceptionHandler;
import com.recosherai.embedding.EmbeddingTestFixtures;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.embedding.provider.EmbeddingProviderException;
import com.recosherai.search.api.SearchController;
import com.recosherai.search.api.SearchResponse;
import com.recosherai.search.config.SearchProperties;
import com.recosherai.search.persistence.LexicalSearchRepository;
import com.recosherai.search.persistence.SemanticSearchRepository;
import com.recosherai.search.service.SearchService;
import com.recosherai.search.service.SearchUnavailableException;

/**
 * End-to-end search tests against real PostgreSQL full-text search and
 * pgvector cosine retrieval. The embedding provider is a deterministic fake so
 * the tests do not depend on Ollama; a separate evaluation test uses the real
 * model.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class SearchIntegrationTest {

    private static final String MODEL = EmbeddingTestFixtures.MODEL;
    private static final String VERSION = EmbeddingTestFixtures.MODEL_VERSION;
    private static final int DIMENSIONS = EmbeddingTestFixtures.DIMENSIONS;

    private static final UUID GAMES = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID DOCUMENTARIES =
            UUID.fromString("30000000-0000-4000-8000-000000000002");
    private static final UUID SERIES = UUID.fromString("30000000-0000-4000-8000-000000000003");
    private static final UUID BOOKS = UUID.fromString("30000000-0000-4000-8000-000000000004");
    private static final UUID MOVIES = UUID.fromString("30000000-0000-4000-8000-000000000005");
    private static final UUID AUDIO = UUID.fromString("30000000-0000-4000-8000-000000000006");

    private static final UUID LANTERN = UUID.fromString("31000000-0000-4000-8000-000000000001");
    private static final UUID DEEP = UUID.fromString("31000000-0000-4000-8000-000000000002");
    private static final UUID MACHINES = UUID.fromString("31000000-0000-4000-8000-000000000003");
    private static final UUID HIDDEN = UUID.fromString("31000000-0000-4000-8000-000000000004");
    private static final UUID FAILED = UUID.fromString("31000000-0000-4000-8000-000000000005");
    private static final UUID FOREIGN = UUID.fromString("31000000-0000-4000-8000-000000000006");
    private static final UUID WRONG_DIMS = UUID.fromString("31000000-0000-4000-8000-000000000007");
    private static final UUID UNEMBEDDED = UUID.fromString("31000000-0000-4000-8000-000000000008");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_search_test")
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
    private SemanticSearchRepository semanticRepository;

    @Autowired
    private LexicalSearchRepository lexicalRepository;

    @Autowired
    private CatalogItemRepository catalogItems;

    @Autowired
    private EmbeddingProperties embeddingProperties;

    @Autowired
    private SearchProperties searchProperties;

    private QueryVectorProvider provider;
    private SearchService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        seedCatalog();
        provider = new QueryVectorProvider(unitVector(0));
        service = new SearchService(
                semanticRepository,
                lexicalRepository,
                catalogItems,
                provider,
                embeddingProperties,
                searchProperties);
        mockMvc = mockMvc(service);
    }

    @Test
    void migrationAddsTheGeneratedSearchVectorAndGinIndex() {
        String dataType = jdbc.queryForObject("""
                SELECT udt_name FROM information_schema.columns
                WHERE table_name = 'catalog_items' AND column_name = 'search_vector'
                """, String.class);
        assertThat(dataType).isEqualTo("tsvector");

        String index = jdbc.queryForObject("""
                SELECT indexdef FROM pg_indexes
                WHERE schemaname = 'public' AND indexname = 'idx_catalog_items_search_vector'
                """, String.class);
        assertThat(index).contains("USING gin").contains("search_vector");

        String vector = jdbc.queryForObject("""
                SELECT search_vector::text FROM catalog_items WHERE id = ?
                """, String.class, LANTERN);
        assertThat(vector).contains("lantern").contains("harbor");
    }

    @Test
    void lexicalSearchMatchesTitleDescriptionCategoryAndTags() {
        assertThat(ids(lexical("lantern", true, null))).containsExactly(LANTERN);
        assertThat(ids(lexical("ocean", true, null))).containsExactly(DEEP);
        assertThat(ids(lexical("documentaries", true, null))).containsExactly(DEEP);
        assertThat(ids(lexical("puzzle", true, null))).containsExactly(LANTERN);
        assertThat(ids(lexical("forgotten systems", true, null))).containsExactly(MACHINES);
    }

    @Test
    void lowInformationLexicalQueriesReturnNothingInsteadOfEverything() {
        assertThat(ids(lexical("the", true, null))).isEmpty();
        assertThat(ids(lexical("and or of", true, null))).isEmpty();

        SearchResponse response = service.search("the", "hybrid", null, null, 0, 10);
        assertThat(response.degraded()).isFalse();
        assertThat(response.content()).isNotEmpty();
        assertThat(response.content())
                .allSatisfy(result -> assertThat(result.signals().lexical()).isFalse());
    }

    @Test
    void semanticSearchReturnsCompatibleReadyEmbeddingsOnly() {
        SearchResponse response = service.search("anything", "semantic", null, null, 0, 10);

        assertThat(response.content()).extracting(result -> result.item().id())
                .containsExactly(LANTERN, DEEP, MACHINES);
        assertThat(response.content()).extracting(result -> result.rank())
                .containsExactly(1, 2, 3);
        assertThat(response.content().getFirst().signals().semanticSimilarity())
                .isEqualTo(1.0);
        assertThat(response.content().get(1).signals().semanticSimilarity())
                .isCloseTo(0.8, org.assertj.core.data.Offset.offset(0.000001));
        assertThat(response.content())
                .noneMatch(result -> result.item().id().equals(HIDDEN))
                .noneMatch(result -> result.item().id().equals(FAILED))
                .noneMatch(result -> result.item().id().equals(FOREIGN))
                .noneMatch(result -> result.item().id().equals(WRONG_DIMS))
                .noneMatch(result -> result.item().id().equals(UNEMBEDDED));
    }

    @Test
    void semanticSearchAppliesCategoryAndActiveFilters() {
        SearchResponse category = service.search(
                "anything", "semantic", "documentaries", null, 0, 10);
        assertThat(category.content()).extracting(result -> result.item().id())
                .containsExactly(DEEP);

        SearchResponse inactive = service.search(
                "anything", "semantic", null, false, 0, 10);
        assertThat(inactive.content()).extracting(result -> result.item().id())
                .containsExactly(HIDDEN);
    }

    @Test
    void hybridSearchDeduplicatesAndExplainsActualParticipation() {
        SearchResponse response = service.search("lantern", "hybrid", null, null, 0, 10);

        assertThat(response.mode()).isEqualTo("hybrid");
        assertThat(response.degraded()).isFalse();
        assertThat(response.content()).extracting(result -> result.item().id())
                .containsExactly(LANTERN, DEEP, MACHINES);

        var first = response.content().getFirst();
        assertThat(first.signals().semanticRank()).isEqualTo(1);
        assertThat(first.signals().lexicalRank()).isEqualTo(1);
        assertThat(first.explanation()).contains("both semantic similarity")
                .contains("lexical terms");

        var second = response.content().get(1);
        assertThat(second.signals().semantic()).isTrue();
        assertThat(second.signals().lexical()).isFalse();
        assertThat(second.explanation()).contains("no lexical term match");
    }

    @Test
    void hybridSearchPreservesCategoryAndActiveFilters() {
        SearchResponse category = service.search(
                "documentaries", "hybrid", "documentaries", null, 0, 10);
        assertThat(category.content()).extracting(result -> result.item().id())
                .containsExactly(DEEP);

        SearchResponse inactive = service.search(
                "archive", "hybrid", null, false, 0, 10);
        assertThat(inactive.content()).extracting(result -> result.item().id())
                .containsExactly(HIDDEN);
    }

    @Test
    void paginationIsDeterministicOverTheFusedSet() {
        SearchResponse first = service.search("lantern", "hybrid", null, null, 0, 1);
        SearchResponse second = service.search("lantern", "hybrid", null, null, 1, 1);
        SearchResponse third = service.search("lantern", "hybrid", null, null, 2, 1);

        assertThat(first.content()).extracting(result -> result.item().id())
                .containsExactly(LANTERN);
        assertThat(second.content()).extracting(result -> result.item().id())
                .containsExactly(DEEP);
        assertThat(third.content()).extracting(result -> result.item().id())
                .containsExactly(MACHINES);
        assertThat(first.content().getFirst().rank()).isEqualTo(1);
        assertThat(second.content().getFirst().rank()).isEqualTo(2);
        assertThat(third.content().getFirst().rank()).isEqualTo(3);
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(3);
    }

    @Test
    void adversarialQueryTextIsParameterizedAndCannotChangeTheQuery() {
        List<UUID> result = ids(lexical("lantern'); DROP TABLE catalog_items; --", true, null));
        assertThat(result).isEmpty();

        Integer tables = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_name = 'catalog_items'",
                Integer.class);
        assertThat(tables).isEqualTo(1);

        SearchResponse response = service.search(
                "' OR 1=1 --", "hybrid", null, null, 0, 10);
        assertThat(response.query()).isEqualTo("' OR 1=1 --");
    }

    @Test
    void modelIdentityMismatchFailsSemanticModeAndDegradesHybridMode() {
        SearchService mismatched = new SearchService(
                semanticRepository,
                lexicalRepository,
                catalogItems,
                new QueryVectorProvider(unitVector(0), "other-model", "v9", DIMENSIONS),
                embeddingProperties,
                searchProperties);

        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> mismatched.search("lantern", "semantic", null, null, 0, 10));
        assertThat(thrown)
                .isInstanceOf(SearchUnavailableException.class)
                .hasMessageContaining("temporarily unavailable");
        assertThat(thrown.getCause()).hasMessageContaining("identity");

        SearchResponse hybrid = mismatched.search("lantern", "hybrid", null, null, 0, 10);
        assertThat(hybrid.degraded()).isTrue();
        assertThat(hybrid.notice()).contains("Semantic ranking is temporarily unavailable");
        assertThat(hybrid.content()).extracting(result -> result.item().id())
                .containsExactly(LANTERN);
        assertThat(hybrid.content().getFirst().signals().lexical()).isTrue();
    }

    @Test
    void providerOutageFallsBackToLexicalInHybridModeButFailsSemanticMode() {
        SearchService failing = new SearchService(
                semanticRepository,
                lexicalRepository,
                catalogItems,
                new FailingProvider(),
                embeddingProperties,
                searchProperties);

        SearchResponse hybrid = failing.search("lantern", "hybrid", null, null, 0, 10);
        assertThat(hybrid.degraded()).isTrue();
        assertThat(hybrid.content()).extracting(result -> result.item().id())
                .containsExactly(LANTERN);
        assertThat(hybrid.content().getFirst().signals().semantic()).isFalse();

        assertThatThrownBy(() -> failing.search("lantern", "semantic", null, null, 0, 10))
                .isInstanceOf(SearchUnavailableException.class);
    }

    @Test
    void httpEndpointReturnsTheEnvelopeAndGroundedExplanations() throws Exception {
        mockMvc.perform(get("/api/v1/search")
                        .param("q", "lantern")
                        .param("mode", "hybrid"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("lantern"))
                .andExpect(jsonPath("$.mode").value("hybrid"))
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.content[0].item.title").value("Lantern Harbor"))
                .andExpect(jsonPath("$.content[0].rank").value(1))
                .andExpect(jsonPath("$.content[0].signals.semantic").value(true))
                .andExpect(jsonPath("$.content[0].signals.lexical").value(true))
                .andExpect(jsonPath("$.content[0].explanation").isNotEmpty())
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void httpEndpointValidatesInputAndMapsDependencyFailures() throws Exception {
        mockMvc.perform(get("/api/v1/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("q must not be blank"));

        mockMvc.perform(get("/api/v1/search").param("q", "lantern").param("mode", "fuzzy"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/search").param("q", "lantern").param("page", "-1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/search").param("q", "lantern").param("size", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/search").param("q", "lantern").param("size", "51"))
                .andExpect(status().isBadRequest());

        SearchService failing = new SearchService(
                semanticRepository,
                lexicalRepository,
                catalogItems,
                new FailingProvider(),
                embeddingProperties,
                searchProperties);

        mockMvc(failing).perform(get("/api/v1/search")
                        .param("q", "lantern")
                        .param("mode", "semantic"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value(
                        "Search is temporarily unavailable"));
    }

    private SearchResponse lexical(String query, boolean active, String category) {
        return service.search(query, "lexical", category, active, 0, 10);
    }

    private static List<UUID> ids(SearchResponse response) {
        return response.content().stream().map(result -> result.item().id()).toList();
    }

    private MockMvc mockMvc(SearchService searchService) {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        return MockMvcBuilders
                .standaloneSetup(new SearchController(searchService, searchProperties))
                .setControllerAdvice(new ApiExceptionHandler())
                .setValidator(validator)
                .build();
    }

    private void seedCatalog() {
        insertCategory(GAMES, "games", "Games");
        insertCategory(DOCUMENTARIES, "documentaries", "Documentaries");
        insertCategory(SERIES, "series", "Series");
        insertCategory(BOOKS, "books", "Books");
        insertCategory(MOVIES, "movies", "Movies");
        insertCategory(AUDIO, "audio", "Audio");

        insertItem(LANTERN, "Lantern Harbor",
                "A cooperative puzzle game about restoring a lighthouse town.",
                GAMES, 2023, true);
        insertItem(DEEP, "Mapping the Deep",
                "Scientists chart the least explored parts of the ocean.",
                DOCUMENTARIES, 2022, true);
        insertItem(MACHINES, "Quiet Machines",
                "A slow-burn series about the people who maintain forgotten systems.",
                SERIES, 2023, true);
        insertItem(HIDDEN, "Hidden Archive",
                "A sealed archive of a city that no longer exists.",
                BOOKS, 2017, false);
        insertItem(FAILED, "Failed Signal",
                "An item whose embedding generation failed.",
                MOVIES, 2021, true);
        insertItem(FOREIGN, "Foreign Model",
                "An item embedded by a different model.",
                MOVIES, 2021, true);
        insertItem(WRONG_DIMS, "Wrong Dimensions",
                "An item embedded with an incompatible vector size.",
                MOVIES, 2021, true);
        insertItem(UNEMBEDDED, "Unembedded Item",
                "An active item with no embedding row at all.",
                AUDIO, 2021, true);

        insertTag(LANTERN, "puzzle");
        insertTag(LANTERN, "cooperative");
        insertTag(DEEP, "science");
        insertTag(MACHINES, "drama");
        insertTag(HIDDEN, "secret");

        storeReadyEmbedding(LANTERN, MODEL, VERSION, DIMENSIONS, unitVector(0));
        storeReadyEmbedding(DEEP, MODEL, VERSION, DIMENSIONS, blendVector(0.8f, 0.6f));
        storeReadyEmbedding(MACHINES, MODEL, VERSION, DIMENSIONS, unitVector(1));
        storeReadyEmbedding(HIDDEN, MODEL, VERSION, DIMENSIONS, unitVector(0));
        storeFailedEmbedding(FAILED);
        storeReadyEmbedding(FOREIGN, "other-model", "v1", DIMENSIONS, unitVector(0));
        storeReadyEmbedding(WRONG_DIMS, MODEL, VERSION, 3, new float[]{1f, 0f, 0f});
    }

    private void insertCategory(UUID id, String slug, String name) {
        jdbc.update("""
                INSERT INTO categories (id, slug, name, description)
                VALUES (?, ?, ?, NULL)
                ON CONFLICT (slug) DO NOTHING
                """, id, slug, name);
    }

    private void insertItem(
            UUID id, String title, String description,
            UUID categoryId, int year, boolean active) {
        jdbc.update("""
                INSERT INTO catalog_items
                    (id, title, description, category_id, release_year, active)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO NOTHING
                """, id, title, description, categoryId, year, active);
    }

    private void insertTag(UUID id, String tag) {
        jdbc.update("""
                INSERT INTO catalog_item_tags (catalog_item_id, tag)
                VALUES (?, ?) ON CONFLICT DO NOTHING
                """, id, tag);
    }

    private void storeReadyEmbedding(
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

    private void storeFailedEmbedding(UUID id) {
        jdbc.update("""
                INSERT INTO catalog_item_embeddings
                    (catalog_item_id, model, model_version, dimensions,
                     content_hash, embedding, status, failure_reason)
                VALUES (?, ?, ?, 768, NULL, NULL, 'FAILED', 'simulated failure')
                ON CONFLICT (catalog_item_id, model, model_version) DO UPDATE SET
                    dimensions = 768,
                    content_hash = NULL,
                    embedding = NULL,
                    status = 'FAILED',
                    failure_reason = 'simulated failure',
                    updated_at = now()
                """, id, MODEL, VERSION);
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

    private static String literal(float[] vector) {
        StringBuilder builder = new StringBuilder(vector.length * 12 + 2).append('[');
        for (int index = 0; index < vector.length; index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(Float.toString(vector[index]));
        }
        return builder.append(']').toString();
    }

    private static final class QueryVectorProvider implements EmbeddingProvider {

        private final float[] vector;
        private final EmbeddingModelDescriptor descriptor;
        private final AtomicInteger calls = new AtomicInteger();

        private QueryVectorProvider(float[] vector) {
            this(vector, MODEL, VERSION, DIMENSIONS);
        }

        private QueryVectorProvider(
                float[] vector, String model, String version, int dimensions) {
            this.vector = vector;
            this.descriptor = new EmbeddingModelDescriptor(
                    model, version, model + ":" + version, dimensions, 16, 6000);
        }

        @Override
        public List<float[]> embedBatch(List<String> inputs) {
            calls.incrementAndGet();
            return inputs.stream().map(input -> vector.clone()).toList();
        }

        @Override
        public EmbeddingModelDescriptor descriptor() {
            return descriptor;
        }
    }

    private static final class FailingProvider implements EmbeddingProvider {

        private final EmbeddingModelDescriptor descriptor = new EmbeddingModelDescriptor(
                MODEL, VERSION, MODEL + ":" + VERSION, DIMENSIONS, 16, 6000);

        @Override
        public List<float[]> embedBatch(List<String> inputs) {
            throw new EmbeddingProviderException("simulated provider outage");
        }

        @Override
        public EmbeddingModelDescriptor descriptor() {
            return descriptor;
        }
    }
}

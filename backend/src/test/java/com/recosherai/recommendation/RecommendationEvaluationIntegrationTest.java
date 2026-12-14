package com.recosherai.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.repository.CategoryRepository;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.evaluation.EvaluationMetrics;
import com.recosherai.recommendation.api.RecommendationApplied;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.config.RecommendationProperties;
import com.recosherai.recommendation.persistence.JdbcRecommendationCandidateRepository;
import com.recosherai.recommendation.service.RecommendationService;

/**
 * Deterministic, synthetic evaluation of discovery, content scoring, and MMR.
 *
 * <p>This is not a benchmark and does not establish production quality. The
 * catalog vectors and judgments are hand-built so the behavior of each
 * strategy is reproducible without Ollama. Latency is measured on this host
 * only.</p>
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class RecommendationEvaluationIntegrationTest {

    private static final String MODEL = "nomic-embed-text";
    private static final String VERSION = "v1.5";
    private static final int DIMENSIONS = 768;
    private static final int K = 5;

    private static final UUID MOVIES = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID DOCS = UUID.fromString("30000000-0000-4000-8000-000000000002");
    private static final UUID BOOKS = UUID.fromString("30000000-0000-4000-8000-000000000003");
    private static final UUID GAMES = UUID.fromString("30000000-0000-4000-8000-000000000004");
    private static final UUID AUDIO = UUID.fromString("30000000-0000-4000-8000-000000000005");

    private static final UUID A1 = itemId(1);
    private static final UUID A2 = itemId(2);
    private static final UUID A3 = itemId(3);
    private static final UUID A4 = itemId(14);
    private static final UUID A5 = itemId(15);
    private static final UUID A6 = itemId(16);
    private static final UUID B1 = itemId(4);
    private static final UUID B2 = itemId(5);
    private static final UUID B3 = itemId(6);
    private static final UUID C1 = itemId(7);
    private static final UUID C2 = itemId(8);
    private static final UUID C3 = itemId(9);
    private static final UUID D1 = itemId(10);
    private static final UUID D2 = itemId(11);
    private static final UUID D3 = itemId(12);
    private static final UUID E1 = itemId(13);

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_recommendation_eval")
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

    private RecommendationService service;
    private Map<UUID, float[]> vectors;
    private int eligibleCatalogSize;

    @BeforeEach
    void setUp() {
        seedCatalog();
        provider();
        service = new RecommendationService(
                new JdbcRecommendationCandidateRepository(jdbc),
                catalogItems,
                categories,
                provider(),
                embeddingProperties,
                recommendationProperties);
        vectors = new LinkedHashMap<>();
        vectors.put(A1, unitVector(0));
        vectors.put(A2, unitVector(0));
        vectors.put(A3, unitVector(0));
        vectors.put(A4, unitVector(0));
        vectors.put(A5, unitVector(0));
        vectors.put(A6, unitVector(0));
        vectors.put(B1, unitVector(1));
        vectors.put(B2, unitVector(1));
        vectors.put(B3, unitVector(1));
        vectors.put(C1, unitVector(2));
        vectors.put(C2, unitVector(2));
        vectors.put(C3, unitVector(2));
        vectors.put(D1, unitVector(3));
        vectors.put(D2, unitVector(3));
        vectors.put(D3, unitVector(3));
        vectors.put(E1, unitVector(4));
        eligibleCatalogSize = 16;
    }

    @Test
    void similarItemAndPreferenceScenarios() {
        Set<UUID> groupA = Set.of(A2, A3, A4, A5, A6);
        Timed discovery = timed(this::discovery);
        Timed noMmr = timed(() -> service.recommend(new RecommendationRequest(
                List.of(A1), List.of(), List.of(), null, null, K, false)));
        Timed mmr = timed(() -> service.recommend(new RecommendationRequest(
                List.of(A1), List.of(), List.of(), null, null, K, true)));

        report("similar", "discovery-baseline", discovery, groupA, Map.of());
        report("similar", "content-no-mmr", noMmr, groupA, Map.of());
        report("similar", "content-mmr", mmr, groupA, Map.of());

        assertThat(noMmr.response().content()).extracting(item -> item.item().id())
                .containsExactly(A2, A3, A4, A5, A6);
        assertThat(mmr.response().content()).extracting(item -> item.item().id())
                .containsExactly(A2, A3, A4, A5, A6);
        assertThat(metrics(noMmr.response(), groupA, Map.of()).recallAtK()).isEqualTo(1.0);
        assertThat(metrics(noMmr.response(), groupA, Map.of()).mrr()).isEqualTo(1.0);
    }

    @Test
    void categoryPreferenceScenarioComparesDiscoveryAndMmrDiversity() {
        Set<UUID> relevant = Set.of(
                A1, A2, A3, A4, A5, A6,
                B1, B2, B3, C1, C2, C3);
        Timed discovery = timed(this::discovery);
        Timed noMmr = timed(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of("movies", "documentaries", "books"),
                null, null, K, false)));
        Timed mmr = timed(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of("movies", "documentaries", "books"),
                null, null, K, true)));

        report("category-preference", "discovery-baseline", discovery, relevant, vectors);
        report("category-preference", "content-no-mmr", noMmr, relevant, vectors);
        report("category-preference", "content-mmr", mmr, relevant, vectors);

        ScenarioMetrics withoutDiversity = metrics(noMmr.response(), relevant, vectors);
        ScenarioMetrics withDiversity = metrics(mmr.response(), relevant, vectors);
        assertThat(withDiversity.precisionAtK()).isEqualTo(withoutDiversity.precisionAtK());
        assertThat(withDiversity.recallAtK()).isEqualTo(withoutDiversity.recallAtK());
        assertThat(withDiversity.intraListDiversity())
                .isGreaterThanOrEqualTo(withoutDiversity.intraListDiversity());
    }

    @Test
    void textPreferenceAndUnrelatedTextScenarios() {
        Set<UUID> relevant = Set.of(B1, B2, B3);
        Timed discovery = timed(this::discovery);
        Timed text = timed(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), "ocean documentary", null, K, false)));

        report("text-preference", "discovery-baseline", discovery, relevant, Map.of());
        report("text-preference", "content-no-mmr", text, relevant, Map.of());

        assertThat(text.response().content()).extracting(item -> item.item().id())
                .containsExactly(B1, B2, B3);
        assertThat(metrics(text.response(), relevant, Map.of()).recallAtK()).isEqualTo(1.0);

        Timed unrelated = timed(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of(), "quantum welding for satellites", null, K, false)));
        assertThat(unrelated.response().content()).isEmpty();
        report("unrelated-text", "content-no-mmr", unrelated, Set.of(), Map.of());
    }

    @Test
    void negativePreferenceScenarioSuppressesTheNearDuplicate() {
        Set<UUID> relevant = Set.of(A2, A3, A4, A5, A6);
        Timed suppressed = timed(() -> service.recommend(new RecommendationRequest(
                List.of(A1), List.of(A2), List.of(), null, null, K, false)));

        report("negative-preference", "content-no-mmr", suppressed, relevant, Map.of());
        assertThat(suppressed.response().content()).isEmpty();
        assertThat(suppressed.response().applied().negativeSuppressedCount()).isEqualTo(4);
        assertThat(suppressed.response().fallback()).isFalse();
    }

    @Test
    void coldStartAndSparseCatalogScenarios() {
        Timed coldStart = timed(this::discovery);
        report("cold-start", "discovery-baseline", coldStart, Set.of(), Map.of());
        assertThat(coldStart.response().personalized()).isFalse();
        assertThat(coldStart.response().content())
                .allSatisfy(item -> assertThat(item.score()).isNull());
        assertThat(metrics(coldStart.response(), Set.of(), Map.of()).coverage())
                .isEqualTo(K / (double) eligibleCatalogSize);

        Timed sparse = timed(() -> service.similar(E1, null, K, false));
        assertThat(sparse.response().content()).isEmpty();
        report("sparse-similar", "content-no-mmr", sparse, Set.of(), Map.of());

        Timed sparseCategory = timed(() -> service.recommend(new RecommendationRequest(
                List.of(), List.of(), List.of("audio"), null, null, K, false)));
        assertThat(sparseCategory.response().content()).extracting(item -> item.item().id())
                .containsExactly(E1);
        report("sparse-category", "content-no-mmr", sparseCategory, Set.of(E1), Map.of());
    }

    @Test
    void contradictoryPreferencesKeepStrongSemanticEvidenceAndDoNotPromoteTheCategory() {
        RecommendationResponse response = service.recommend(new RecommendationRequest(
                List.of(A1), List.of(), List.of("games"), null, null, K, false));

        assertThat(response.content()).extracting(item -> item.item().id())
                .containsExactly(A2, A3, A4, A5, A6);
        assertThat(response.content())
                .noneMatch(item -> item.item().id().equals(D1));
    }

    private RecommendationResponse discovery() {
        return service.discovery(null, K, false, false, new RecommendationApplied(
                null, List.of(), List.of(), List.of(), null, null, false, 0));
    }

    private void report(
            String scenario,
            String strategy,
            Timed timed,
            Set<UUID> relevant,
            Map<UUID, float[]> vectorMap) {
        ScenarioMetrics metrics = metrics(timed.response(), relevant, vectorMap);
        System.out.printf(Locale.ROOT,
                "[recommendation-eval] scenario=%s strategy=%s returned=%d "
                        + "P@%d=%.4f R@%d=%.4f NDCG@%d=%.4f MRR=%.4f "
                        + "coverage=%.4f diversity=%.4f latencyMicros=%d%n",
                scenario, strategy, timed.response().content().size(),
                K, metrics.precisionAtK(), K, metrics.recallAtK(),
                K, metrics.ndcgAtK(), metrics.mrr(),
                metrics.coverage(), metrics.intraListDiversity(), timed.latencyMicros());
    }

    private Timed timed(Supplier<RecommendationResponse> call) {
        long start = System.nanoTime();
        RecommendationResponse response = call.get();
        return new Timed(response, (System.nanoTime() - start) / 1_000);
    }

    private ScenarioMetrics metrics(
            RecommendationResponse response,
            Set<UUID> relevant,
            Map<UUID, float[]> vectorMap) {
        List<UUID> ranked = response.content().stream()
                .map(item -> item.item().id())
                .toList();
        double precision = EvaluationMetrics.precisionAtK(ranked, relevant, K);
        double recall = EvaluationMetrics.recallAtK(ranked, relevant, K);
        double ndcg = EvaluationMetrics.ndcgAtK(ranked, relevant, K);
        double mrr = EvaluationMetrics.reciprocalRank(ranked, relevant, K);
        double coverage = eligibleCatalogSize == 0
                ? 0.0
                : new LinkedHashSet<>(ranked).size() / (double) eligibleCatalogSize;
        double diversity = EvaluationMetrics.intraListDiversity(ranked, vectorMap);

        return new ScenarioMetrics(precision, recall, ndcg, mrr, coverage, diversity);
    }

    private void seedCatalog() {
        insertCategory(MOVIES, "movies", "Movies");
        insertCategory(DOCS, "documentaries", "Documentaries");
        insertCategory(BOOKS, "books", "Books");
        insertCategory(GAMES, "games", "Games");
        insertCategory(AUDIO, "audio", "Audio");

        insertItem(A1, "Movie One", MOVIES, 2025, 0);
        insertItem(A2, "Movie Two", MOVIES, 2024, 0);
        insertItem(A3, "Movie Three", MOVIES, 2023, 0);
        insertItem(A4, "Movie Four", MOVIES, 2022, 0);
        insertItem(A5, "Movie Five", MOVIES, 2021, 0);
        insertItem(A6, "Movie Six", MOVIES, 2020, 0);
        insertItem(B1, "Doc One", DOCS, 2019, 1);
        insertItem(B2, "Doc Two", DOCS, 2018, 1);
        insertItem(B3, "Doc Three", DOCS, 2017, 1);
        insertItem(C1, "Book One", BOOKS, 2016, 2);
        insertItem(C2, "Book Two", BOOKS, 2015, 2);
        insertItem(C3, "Book Three", BOOKS, 2014, 2);
        insertItem(D1, "Game One", GAMES, 2013, 3);
        insertItem(D2, "Game Two", GAMES, 2012, 3);
        insertItem(D3, "Game Three", GAMES, 2011, 3);
        insertItem(E1, "Audio One", AUDIO, 2010, 4);
    }

    private void insertCategory(UUID id, String slug, String name) {
        jdbc.update("""
                INSERT INTO categories (id, slug, name, description)
                VALUES (?, ?, ?, NULL) ON CONFLICT (slug) DO NOTHING
                """, id, slug, name);
    }

    private void insertItem(
            UUID id, String title, UUID categoryId, int year, int vectorIndex) {
        jdbc.update("""
                INSERT INTO catalog_items
                    (id, title, description, category_id, release_year, active)
                VALUES (?, ?, ?, ?, ?, true) ON CONFLICT (id) DO NOTHING
                """, id, title, title + " description", categoryId, year);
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
                """, id, MODEL, VERSION, DIMENSIONS, "b".repeat(64),
                literal(unitVector(vectorIndex)));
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

    private static EmbeddingProvider provider() {
        return new EmbeddingProvider() {
            @Override
            public List<float[]> embedBatch(List<String> inputs) {
                List<float[]> output = new ArrayList<>(inputs.size());
                for (String input : inputs) {
                    output.add(embed(input));
                }
                return output;
            }

            @Override
            public float[] embed(String input) {
                return switch (input) {
                    case "ocean documentary" -> unitVector(1);
                    case "quantum welding for satellites" -> unitVector(10);
                    default -> unitVector(11);
                };
            }

            @Override
            public EmbeddingModelDescriptor descriptor() {
                return new EmbeddingModelDescriptor(
                        MODEL, VERSION, MODEL + ":" + VERSION, DIMENSIONS, 16, 6000);
            }
        };
    }

    private static UUID itemId(int index) {
        return UUID.fromString(String.format(
                "40000000-0000-4000-8000-%012d", index));
    }

    private record Timed(RecommendationResponse response, long latencyMicros) {
    }

    private record ScenarioMetrics(
            double precisionAtK,
            double recallAtK,
            double ndcgAtK,
            double mrr,
            double coverage,
            double intraListDiversity) {
    }
}

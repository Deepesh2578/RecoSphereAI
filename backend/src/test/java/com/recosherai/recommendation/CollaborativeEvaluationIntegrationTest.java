package com.recosherai.recommendation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
import com.recosherai.identity.persistence.FeedbackRepository;
import com.recosherai.identity.persistence.PositiveSeed;
import com.recosherai.recommendation.api.RecommendationApplied;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.config.CollaborativeProperties;
import com.recosherai.recommendation.config.HybridProperties;
import com.recosherai.recommendation.config.RecommendationProperties;
import com.recosherai.recommendation.domain.CollaborativeCandidate;
import com.recosherai.recommendation.domain.ItemItemCollaborativeScorer;
import com.recosherai.recommendation.persistence.CollaborativeCandidateRow;
import com.recosherai.recommendation.persistence.JdbcCollaborativeCandidateRepository;
import com.recosherai.recommendation.persistence.JdbcRecommendationCandidateRepository;
import com.recosherai.recommendation.service.HybridRecommendationService;
import com.recosherai.recommendation.service.RecommendationService;

/**
 * Deterministic, synthetic multi-user holdout evaluation.
 *
 * <p>The population is built so that the held-out item is weakly related to the
 * requester's seeds in embedding space but strongly co-preferred by other users.
 * Content-only ranking therefore misses it, collaborative ranking recovers it,
 * and the hybrid keeps it while retaining the content candidates.</p>
 *
 * <p>This is not a benchmark and does not establish production quality. All
 * accounts, feedback, and vectors are synthetic and the test rolls back. Real
 * usage data is not available in this environment.</p>
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class CollaborativeEvaluationIntegrationTest {

    private static final String MODEL = "nomic-embed-text";
    private static final String VERSION = "v1.5";
    private static final int DIMENSIONS = 768;
    private static final int K = 5;
    private static final int ELIGIBLE_CATALOG_SIZE = 13;

    private static final UUID CATEGORY_MOVIES =
            uuid("30000000-0000-4000-8000-000000000001");
    private static final UUID CATEGORY_DOCS =
            uuid("30000000-0000-4000-8000-000000000002");
    private static final UUID CATEGORY_BOOKS =
            uuid("30000000-0000-4000-8000-000000000003");

    private static final List<UUID> MOVIES = List.of(
            item(1), item(2), item(3), item(4), item(5));
    private static final List<UUID> DOCS = List.of(
            item(6), item(7), item(8), item(9), item(10));
    private static final List<UUID> BOOKS = List.of(item(11), item(12), item(13));

    private static final UUID REQUESTER = uuid("50000000-0000-4000-8000-000000000000");
    private static final List<UUID> BRIDGES = List.of(
            uuid("50000000-0000-4000-8000-000000000001"),
            uuid("50000000-0000-4000-8000-000000000002"),
            uuid("50000000-0000-4000-8000-000000000003"));
    private static final List<UUID> DOC_GROUP = List.of(
            uuid("50000000-0000-4000-8000-000000000004"),
            uuid("50000000-0000-4000-8000-000000000005"));
    private static final UUID COLD_REQUESTER =
            uuid("50000000-0000-4000-8000-000000000006");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_collaborative_eval")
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

    private FeedbackRepository feedback;
    private JdbcCollaborativeCandidateRepository collaborativeCandidates;
    private RecommendationService content;
    private HybridRecommendationService hybrid;

    @BeforeEach
    void setUp() {
        seedCatalog();
        seedPopulation();
        feedback = new FeedbackRepository(jdbc);
        JdbcRecommendationCandidateRepository candidateRepository =
                new JdbcRecommendationCandidateRepository(jdbc);
        collaborativeCandidates = new JdbcCollaborativeCandidateRepository(jdbc);
        content = new RecommendationService(
                candidateRepository,
                catalogItems,
                categories,
                provider(),
                embeddingProperties,
                recommendationProperties);
        hybrid = new HybridRecommendationService(
                content,
                collaborativeCandidates,
                candidateRepository,
                catalogItems,
                feedback,
                recommendationProperties,
                new CollaborativeProperties(2, 2, 0.50, 0.05, 1.0, 50_000, 2, 100),
                new HybridProperties(0.65, 0.35),
                embeddingProperties);
    }

    @Test
    void holdoutComparesDiscoveryContentCollaborativeAndHybrid() {
        // Holdout: a documentary linked to the requester's movie seeds only by
        // other users' explicit co-preferences.
        UUID holdout = DOCS.get(0);
        Set<UUID> relevant = Set.of(holdout);

        RecommendationRequest request = new RecommendationRequest(
                List.of(MOVIES.get(0), MOVIES.get(1)),
                List.of(), List.of(), null, null, K, false);
        List<PositiveSeed> seeds = feedback.findPositiveSeeds(REQUESTER, 10);
        List<UUID> engaged = feedback.findEngagedItemIds(REQUESTER, 200);

        Timed discovery = timed(() -> content.discovery(null, K, false, false,
                new RecommendationApplied(null, List.of(), List.of(), List.of(),
                        null, null, false, 0)));
        Timed contentOnly = timed(() -> content.recommend(request, engaged));
        Timed collaborativeOnly = timed(() -> collaborativeOnly(seeds, engaged));
        Timed hybridResult = timed(() -> hybrid.recommend(
                REQUESTER, request, seeds, engaged));

        report("holdout", "discovery-baseline", discovery, relevant);
        report("holdout", "content-only", contentOnly, relevant);
        report("holdout", "collaborative-only", collaborativeOnly, relevant);
        report("holdout", "hybrid", hybridResult, relevant);

        assertThat(contentOnly.response().content())
                .extracting(item -> item.item().id())
                .doesNotContain(holdout);
        assertThat(collaborativeOnly.response().content())
                .extracting(item -> item.item().id())
                .contains(holdout);
        assertThat(collaborativeOnly.response().content().getFirst().item().id())
                .isEqualTo(holdout);

        RecommendationResponse hybridResponse = hybridResult.response();
        assertThat(hybridResponse.strategy()).isEqualTo("hybrid");
        assertThat(hybridResponse.collaborative().applied()).isTrue();
        assertThat(hybridResponse.collaborative().maxSupport()).isGreaterThanOrEqualTo(2);
        assertThat(hybridResponse.content())
                .extracting(item -> item.item().id())
                .contains(holdout);
        assertThat(hybridResponse.content())
                .extracting(item -> item.item().id())
                .contains(MOVIES.get(2), MOVIES.get(3), MOVIES.get(4));
        assertThat(metrics(hybridResponse, relevant).recallAtK()).isEqualTo(1.0);
        assertThat(metrics(contentOnly.response(), relevant).recallAtK()).isZero();
        assertThat(metrics(collaborativeOnly.response(), relevant).recallAtK())
                .isEqualTo(1.0);

        // Aggregate-only metadata: counts are exposed, user identifiers are not.
        assertThat(hybridResponse.collaborative().seedCount()).isEqualTo(2);
        assertThat(hybridResponse.collaborative().reason()).isNull();
    }

    @Test
    void hybridPreservesContentBehaviourWhenCollaborativeEvidenceIsAbsent() {
        RecommendationRequest request = new RecommendationRequest(
                List.of(BOOKS.get(0), BOOKS.get(1)),
                List.of(), List.of(), null, null, K, false);
        List<PositiveSeed> seeds = feedback.findPositiveSeeds(COLD_REQUESTER, 10);
        List<UUID> engaged = feedback.findEngagedItemIds(COLD_REQUESTER, 200);

        RecommendationResponse response = hybrid.recommend(
                COLD_REQUESTER, request, seeds, engaged);

        assertThat(response.collaborative().applied()).isFalse();
        assertThat(response.collaborative().reason())
                .isEqualTo("no_supported_neighbors");
        assertThat(response.strategy()).isEqualTo("preferences");
        assertThat(response.content())
                .extracting(item -> item.item().id())
                .contains(BOOKS.get(2));
        assertThat(response.content())
                .allSatisfy(item -> assertThat(item.signals().collaborativeApplied())
                        .isFalse());
    }

    private RecommendationResponse collaborativeOnly(
            List<PositiveSeed> seeds, List<UUID> engaged) {
        List<CollaborativeCandidateRow> rows = collaborativeCandidates.findCandidates(
                REQUESTER,
                seeds,
                engaged,
                0.50,
                2,
                100,
                2);
        CollaborativeProperties properties =
                new CollaborativeProperties(2, 2, 0.50, 0.05, 1.0, 50_000, 2, 100);
        List<CollaborativeCandidate> ranked = new ArrayList<>();
        for (CollaborativeCandidateRow row : rows) {
            double score = ItemItemCollaborativeScorer.normalize(
                    row.rawScore(), row.support(), properties);
            if (score > 0.0) {
                ranked.add(new CollaborativeCandidate(row.id(), row.rawScore(), score, row.support()));
            }
        }
        ranked.sort(Comparator
                .comparingDouble(CollaborativeCandidate::score)
                .reversed()
                .thenComparing(CollaborativeCandidate::support, Comparator.reverseOrder())
                .thenComparing(CollaborativeCandidate::id));
        List<UUID> ids = ranked.stream().limit(K).map(CollaborativeCandidate::id).toList();
        return syntheticResponse("collaborative", ids);
    }

    /**
     * The evaluation only needs the ranked identifier list. A minimal response
     * keeps the metric helpers identical for every strategy.
     */
    private RecommendationResponse syntheticResponse(String strategy, List<UUID> ids) {
        List<com.recosherai.recommendation.api.RecommendationItem> items = new ArrayList<>();
        for (int index = 0; index < ids.size(); index++) {
            UUID id = ids.get(index);
            items.add(new com.recosherai.recommendation.api.RecommendationItem(
                    new com.recosherai.catalog.api.CatalogItemSummary(
                            id, "Item " + id, CATEGORY_MOVIES, "movies", "Movies",
                            2024, true, List.of(), Instant.EPOCH, Instant.EPOCH),
                    index + 1,
                    1.0,
                    new com.recosherai.recommendation.api.RecommendationSignals(
                            null, null, null, false, List.of("collaborative"),
                            false, false, null, 1.0, 2, true),
                    List.of("Synthetic collaborative evaluation item.")));
        }
        return new RecommendationResponse(
                strategy,
                true,
                false,
                null,
                new RecommendationApplied(null, List.of(), List.of(), List.of(),
                        null, null, false, 0),
                List.copyOf(items),
                K,
                ids.size(),
                false,
                "none");
    }

    private void report(
            String scenario, String strategy, Timed timed, Set<UUID> relevant) {
        ScenarioMetrics metrics = metrics(timed.response(), relevant);
        System.out.printf(Locale.ROOT,
                "[phase8-eval] scenario=%s strategy=%s returned=%d "
                        + "P@%d=%.4f R@%d=%.4f NDCG@%d=%.4f MRR=%.4f "
                        + "coverage=%.4f latencyMicros=%d%n",
                scenario, strategy, timed.response().content().size(),
                K, metrics.precisionAtK(), K, metrics.recallAtK(),
                K, metrics.ndcgAtK(), metrics.mrr(),
                metrics.coverage(), timed.latencyMicros());
    }

    private Timed timed(Supplier<RecommendationResponse> call) {
        long start = System.nanoTime();
        RecommendationResponse response = call.get();
        return new Timed(response, (System.nanoTime() - start) / 1_000);
    }

    private ScenarioMetrics metrics(RecommendationResponse response, Set<UUID> relevant) {
        List<UUID> ranked = response.content().stream()
                .map(item -> item.item().id())
                .toList();
        double precision = EvaluationMetrics.precisionAtK(ranked, relevant, K);
        double recall = EvaluationMetrics.recallAtK(ranked, relevant, K);
        double ndcg = EvaluationMetrics.ndcgAtK(ranked, relevant, K);
        double mrr = EvaluationMetrics.reciprocalRank(ranked, relevant, K);
        double coverage = new LinkedHashSet<>(ranked).size() / (double) ELIGIBLE_CATALOG_SIZE;
        return new ScenarioMetrics(precision, recall, ndcg, mrr, coverage);
    }

    private void seedCatalog() {
        insertCategory(CATEGORY_MOVIES, "movies", "Movies");
        insertCategory(CATEGORY_DOCS, "documentaries", "Documentaries");
        insertCategory(CATEGORY_BOOKS, "books", "Books");
        for (int index = 0; index < MOVIES.size(); index++) {
            insertItem(MOVIES.get(index), "Movie " + (index + 1), CATEGORY_MOVIES, index);
        }
        for (int index = 0; index < DOCS.size(); index++) {
            insertItem(DOCS.get(index), "Doc " + (index + 1), CATEGORY_DOCS, index);
        }
        for (int index = 0; index < BOOKS.size(); index++) {
            insertItem(BOOKS.get(index), "Book " + (index + 1), CATEGORY_BOOKS, index);
        }
    }

    private void seedPopulation() {
        insertUser(REQUESTER, "requester_a");
        insertUser(COLD_REQUESTER, "requester_cold");
        for (int index = 0; index < BRIDGES.size(); index++) {
            insertUser(BRIDGES.get(index), "bridge_" + (index + 1));
        }
        for (int index = 0; index < DOC_GROUP.size(); index++) {
            insertUser(DOC_GROUP.get(index), "doc_group_" + (index + 1));
        }

        // The requester's positive seeds.
        like(REQUESTER, MOVIES.get(0));
        like(REQUESTER, MOVIES.get(1));

        // Three other users co-prefer both movie seeds and two documentaries.
        // This is the only bridge between the two themes.
        for (UUID bridge : BRIDGES) {
            like(bridge, MOVIES.get(0));
            like(bridge, MOVIES.get(1));
            like(bridge, DOCS.get(0));
            like(bridge, DOCS.get(1));
        }

        // Documentary-only users give the documentary side a real support base.
        for (UUID user : DOC_GROUP) {
            like(user, DOCS.get(0));
            like(user, DOCS.get(1));
            like(user, DOCS.get(2));
            like(user, DOCS.get(3));
        }

        // A cold-start requester with no co-preference partners.
        like(COLD_REQUESTER, BOOKS.get(0));
        like(COLD_REQUESTER, BOOKS.get(1));
    }

    private void insertCategory(UUID id, String slug, String name) {
        jdbc.update("""
                INSERT INTO categories (id, slug, name)
                VALUES (?, ?, ?) ON CONFLICT (slug) DO NOTHING
                """, id, slug, name);
    }

    private void insertItem(UUID id, String title, UUID categoryId, int vectorIndex) {
        jdbc.update("""
                INSERT INTO catalog_items
                    (id, title, description, category_id, release_year, active)
                VALUES (?, ?, ?, ?, 2024, true)
                ON CONFLICT (id) DO NOTHING
                """, id, title, title + " description", categoryId);
        int theme = themeIndex(categoryId);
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
                """, id, MODEL, VERSION, DIMENSIONS, "c".repeat(64),
                literal(unitVector(theme, vectorIndex)));
    }

    private static int themeIndex(UUID categoryId) {
        if (categoryId.equals(CATEGORY_MOVIES)) {
            return 0;
        }
        if (categoryId.equals(CATEGORY_DOCS)) {
            return 1;
        }
        return 2;
    }

    private void insertUser(UUID id, String username) {
        jdbc.update("""
                INSERT INTO users (id, username, password_hash, role, enabled)
                VALUES (?, ?, '$2a$12$abcdefghijklmnopqrstuv', 'USER', true)
                ON CONFLICT (id) DO NOTHING
                """, id, username);
    }

    private void like(UUID userId, UUID itemId) {
        jdbc.update("""
                INSERT INTO user_item_feedback
                    (user_id, catalog_item_id, sentiment, saved)
                VALUES (?, ?, 'LIKE', false)
                ON CONFLICT (user_id, catalog_item_id) DO UPDATE
                    SET sentiment = 'LIKE', saved = false
                """, userId, itemId);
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

    /**
     * Every item in a theme shares the same dominant dimension, with a small
     * per-item offset so exact ties do not hide ordering behavior.
     */
    private static float[] unitVector(int theme, int itemIndex) {
        float[] vector = new float[DIMENSIONS];
        vector[theme] = 1f;
        vector[theme + 3] = itemIndex / 1000f;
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
                return unitVector(9, 0);
            }

            @Override
            public EmbeddingModelDescriptor descriptor() {
                return new EmbeddingModelDescriptor(
                        MODEL, VERSION, MODEL + ":" + VERSION, DIMENSIONS, 16, 6000);
            }
        };
    }

    private static UUID item(int index) {
        return UUID.fromString(String.format(
                "40000000-0000-4000-8000-%012d", index));
    }

    private static UUID uuid(String value) {
        return UUID.fromString(value);
    }

    private record Timed(RecommendationResponse response, long latencyMicros) {
    }

    private record ScenarioMetrics(
            double precisionAtK,
            double recallAtK,
            double ndcgAtK,
            double mrr,
            double coverage) {
    }
}

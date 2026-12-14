package com.recosherai.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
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
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.embedding.service.CatalogEmbeddingService;
import com.recosherai.embedding.service.EmbeddingRunResult;
import com.recosherai.search.api.SearchResponse;
import com.recosherai.search.config.SearchProperties;
import com.recosherai.search.persistence.LexicalSearchRepository;
import com.recosherai.search.persistence.SemanticSearchRepository;
import com.recosherai.search.service.SearchService;

/**
 * Small, deterministic evaluation of lexical, semantic, and hybrid retrieval
 * using the real local embedding model.
 *
 * <p>This is not a benchmark and not a claim of production quality. The
 * catalog and relevance judgments are synthetic and were written for this
 * project; the test exists to make the retrieval behaviour and its limitations
 * measurable and reproducible. It is skipped when Ollama or the configured
 * model is unavailable.</p>
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class SearchEvaluationIntegrationTest {

    private static final int K = 5;
    private static final String OLLAMA_BASE_URL = System.getenv()
            .getOrDefault("OLLAMA_BASE_URL", "http://127.0.0.1:11434");

    private static boolean ollamaAvailable;

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_search_eval")
            .withUsername("recosphere")
            .withPassword("test-password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("recosphere.embedding.base-url", () -> OLLAMA_BASE_URL);
    }

    @BeforeAll
    static void checkOllamaAvailability() {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(1))
                    .build();
            HttpRequest request = HttpRequest.newBuilder(
                            URI.create(OLLAMA_BASE_URL + "/api/tags"))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(
                    request, HttpResponse.BodyHandlers.ofString());
            ollamaAvailable = response.statusCode() == 200
                    && response.body().contains("\"nomic-embed-text:v1.5\"");
        } catch (Exception exception) {
            ollamaAvailable = false;
        }
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EmbeddingProvider provider;

    @Autowired
    private CatalogEmbeddingService embeddingService;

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

    private SearchService service;

    @BeforeEach
    void setUp() {
        seedDataset();
        service = new SearchService(
                semanticRepository,
                lexicalRepository,
                catalogItems,
                provider,
                embeddingProperties,
                searchProperties);
    }

    @Test
    void evaluatesModesOnTheDeterministicDataset() {
        assumeTrue(ollamaAvailable,
                "Ollama or nomic-embed-text:v1.5 is unavailable; evaluation skipped");

        EmbeddingRunResult embeddingRun = embeddingService.run(100, false, false);
        assertThat(embeddingRun.failed()).isZero();
        assertThat(embeddingRun.embedded()).isEqualTo(Items.ALL.size());

        // Warm the model so the first measured query is not dominated by load.
        service.search("warm up", "semantic", null, null, 0, K);

        List<Query> queries = queries();
        ModeMetrics lexical = evaluate("lexical", queries);
        ModeMetrics semantic = evaluate("semantic", queries);
        ModeMetrics hybrid = evaluate("hybrid", queries);

        System.out.println();
        System.out.println("=== Phase 5 search evaluation (K=" + K + ") ===");
        System.out.println("datasetItems=" + Items.ALL.size()
                + ", queries=" + queries.size()
                + ", embeddingModel=" + embeddingProperties.modelTag());
        System.out.println(lexical);
        System.out.println(semantic);
        System.out.println(hybrid);

        Query noMatch = queries.stream()
                .filter(query -> query.relevant().isEmpty())
                .findFirst()
                .orElseThrow();
        for (String mode : List.of("lexical", "semantic", "hybrid")) {
            SearchResponse response = service.search(
                    noMatch.text(), mode, noMatch.category(), true, 0, K);
            System.out.println("noMatch mode=" + mode
                    + " query=\"" + noMatch.text() + "\""
                    + " results=" + response.content().size());
        }
        System.out.println("=== end evaluation ===");

        for (ModeMetrics metrics : List.of(lexical, semantic, hybrid)) {
            assertThat(metrics.precisionAtK()).isBetween(0.0, 1.0);
            assertThat(metrics.recallAtK()).isBetween(0.0, 1.0);
            assertThat(metrics.mrr()).isBetween(0.0, 1.0);
            assertThat(metrics.ndcgAtK()).isBetween(0.0, 1.0);
            assertThat(metrics.meanLatencyMs()).isGreaterThanOrEqualTo(0.0);
        }

        // Minimal sanity checks: exact and partial title queries must be
        // retrievable lexically and in the default hybrid mode.
        assertRetrieved("lexical", Queries.EXACT_TITLE);
        assertRetrieved("hybrid", Queries.EXACT_TITLE);
        assertRetrieved("lexical", Queries.PARTIAL_TITLE);
        assertRetrieved("hybrid", Queries.PARTIAL_TITLE);

        SearchResponse noMatchLexical = service.search(
                noMatch.text(), "lexical", noMatch.category(), true, 0, K);
        assertThat(noMatchLexical.content()).isEmpty();
    }

    private void assertRetrieved(String mode, Query query) {
        SearchResponse response = service.search(
                query.text(), mode, query.category(), true, 0, K);
        assertThat(response.content())
                .extracting(result -> result.item().id())
                .containsAnyElementsOf(query.relevant());
    }

    private ModeMetrics evaluate(String mode, List<Query> queries) {
        double precision = 0.0;
        double recall = 0.0;
        double mrr = 0.0;
        double ndcg = 0.0;
        int measured = 0;
        List<Long> latencies = new ArrayList<>();

        for (Query query : queries) {
            long started = System.nanoTime();
            SearchResponse response = service.search(
                    query.text(), mode, query.category(), true, 0, K);
            latencies.add((System.nanoTime() - started) / 1_000_000);

            if (query.relevant().isEmpty()) {
                continue;
            }

            List<UUID> retrieved = response.content().stream()
                    .map(result -> result.item().id())
                    .toList();
            int hits = (int) retrieved.stream()
                    .filter(query.relevant()::contains)
                    .count();

            precision += hits / (double) K;
            recall += hits / (double) query.relevant().size();

            for (int index = 0; index < retrieved.size(); index++) {
                if (query.relevant().contains(retrieved.get(index))) {
                    mrr += 1.0 / (index + 1);
                    break;
                }
            }

            double dcg = 0.0;
            for (int index = 0; index < Math.min(retrieved.size(), K); index++) {
                if (query.relevant().contains(retrieved.get(index))) {
                    dcg += 1.0 / (Math.log(index + 2) / Math.log(2));
                }
            }
            int idealHits = Math.min(query.relevant().size(), K);
            double idcg = 0.0;
            for (int index = 0; index < idealHits; index++) {
                idcg += 1.0 / (Math.log(index + 2) / Math.log(2));
            }
            ndcg += idcg == 0.0 ? 0.0 : dcg / idcg;

            measured++;
        }

        return new ModeMetrics(
                mode,
                measured,
                precision / measured,
                recall / measured,
                mrr / measured,
                ndcg / measured,
                average(latencies),
                percentile95(latencies));
    }

    private static double average(List<Long> values) {
        return values.stream().mapToLong(Long::longValue).average().orElse(0.0);
    }

    private static double percentile95(List<Long> values) {
        if (values.isEmpty()) {
            return 0.0;
        }
        List<Long> sorted = values.stream().sorted().toList();
        int index = (int) Math.ceil(sorted.size() * 0.95) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
    }

    private void seedDataset() {
        jdbc.update("DELETE FROM catalog_item_embeddings");
        jdbc.update("DELETE FROM catalog_item_tags");
        jdbc.update("DELETE FROM catalog_items");
        jdbc.update("DELETE FROM categories");

        for (Category category : Category.values()) {
            jdbc.update("""
                    INSERT INTO categories (id, slug, name, description)
                    VALUES (?, ?, ?, ?)
                    """, category.id, category.slug, category.name, null);
        }

        for (Item item : Items.ALL) {
            jdbc.update("""
                    INSERT INTO catalog_items
                        (id, title, description, category_id, release_year, active)
                    VALUES (?, ?, ?, ?, ?, true)
                    """, item.id(), item.title(), item.description(),
                    item.category().id, item.releaseYear());
            for (String tag : item.tags()) {
                jdbc.update("""
                        INSERT INTO catalog_item_tags (catalog_item_id, tag)
                        VALUES (?, ?)
                        """, item.id(), tag);
            }
        }
    }

    private static List<Query> queries() {
        return List.of(
                Queries.EXACT_TITLE,
                new Query("Mapping the Deep", null, Set.of(Items.DEEP.id())),
                Queries.PARTIAL_TITLE,
                new Query("Frequency", null, Set.of(Items.FREQUENCY.id())),
                new Query("lighthouse", null, Set.of(Items.LANTERN.id())),
                new Query("cozy", null, Set.of(Items.GARDEN.id())),
                new Query("a game where you repair a seaside beacon", null,
                        Set.of(Items.LANTERN.id())),
                new Query("researchers studying the darkest parts of the sea", null,
                        Set.of(Items.DEEP.id())),
                new Query("instrumental songs for the early morning hours", null,
                        Set.of(Items.FREQUENCY.id())),
                new Query("memory", "books", Set.of(Items.SALT.id())),
                new Query("ocean", "documentaries", Set.of(Items.DEEP.id())),
                new Query("puzzle", null,
                        Set.of(Items.LANTERN.id(), Items.GARDEN.id(), Items.MUSEUM.id())),
                new Query("mystery", null,
                        Set.of(Items.SIGNAL.id(), Items.ORBIT.id(), Items.MUSEUM.id())),
                new Query("submarine warfare in the arctic", null, Set.of()),
                Queries.LOW_INFORMATION);
    }

    record Query(String text, String category, Set<UUID> relevant) {
    }

    record ModeMetrics(
            String mode,
            int measuredQueries,
            double precisionAtK,
            double recallAtK,
            double mrr,
            double ndcgAtK,
            double meanLatencyMs,
            double p95LatencyMs) {

        @Override
        public String toString() {
            return String.format(
                    Locale.ROOT,
                    "mode=%s measuredQueries=%d precision@%d=%.4f recall@%d=%.4f "
                            + "mrr=%.4f ndcg@%d=%.4f meanLatencyMs=%.1f p95LatencyMs=%.0f",
                    mode, measuredQueries, K, precisionAtK, K, recallAtK,
                    mrr, K, ndcgAtK, meanLatencyMs, p95LatencyMs);
        }
    }

    enum Category {
        MOVIES("40000000-0000-4000-8000-000000000001", "movies", "Movies"),
        SERIES("40000000-0000-4000-8000-000000000002", "series", "Series"),
        DOCUMENTARIES("40000000-0000-4000-8000-000000000003", "documentaries",
                "Documentaries"),
        BOOKS("40000000-0000-4000-8000-000000000004", "books", "Books"),
        GAMES("40000000-0000-4000-8000-000000000005", "games", "Games"),
        AUDIO("40000000-0000-4000-8000-000000000006", "audio", "Audio");

        final UUID id;
        final String slug;
        final String name;

        Category(String id, String slug, String name) {
            this.id = UUID.fromString(id);
            this.slug = slug;
            this.name = name;
        }
    }

    record Item(
            UUID id, String title, String description,
            Category category, int releaseYear, List<String> tags) {
    }

    static final class Items {

        static final Item LANTERN = item("41000000-0000-4000-8000-000000000001",
                "Lantern Harbor",
                "A cooperative puzzle game about restoring a lighthouse town.",
                Category.GAMES, 2023, "cooperative", "puzzle");
        static final Item DEEP = item("41000000-0000-4000-8000-000000000002",
                "Mapping the Deep",
                "Marine scientists chart the least explored parts of the ocean.",
                Category.DOCUMENTARIES, 2022, "science", "ocean");
        static final Item SIGNAL = item("41000000-0000-4000-8000-000000000003",
                "Signal at Low Tide",
                "A coastal radio operator hears a transmission from next week.",
                Category.MOVIES, 2019, "mystery", "drama");
        static final Item ORBIT = item("41000000-0000-4000-8000-000000000004",
                "The Cartographer's Orbit",
                "A surveyor maps a space station that keeps rearranging itself.",
                Category.MOVIES, 2021, "science-fiction", "mystery");
        static final Item QUIET = item("41000000-0000-4000-8000-000000000005",
                "Quiet Machines",
                "A slow-burn series about the people who maintain forgotten systems.",
                Category.SERIES, 2023, "drama", "science-fiction");
        static final Item OSLO = item("41000000-0000-4000-8000-000000000006",
                "Nine Winters in Oslo",
                "A family saga spanning ten cold seasons in Norway.",
                Category.SERIES, 2020, "drama");
        static final Item CINEMA = item("41000000-0000-4000-8000-000000000007",
                "The Last Analog Cinema",
                "A documentary about projectionists preserving film in a digital age.",
                Category.DOCUMENTARIES, 2018, "film");
        static final Item SALT = item("41000000-0000-4000-8000-000000000008",
                "The Salt Archive",
                "A novel about memory, libraries, and a city built on salt.",
                Category.BOOKS, 2017, "fantasy", "literary");
        static final Item SYSTEMS = item("41000000-0000-4000-8000-000000000009",
                "Small Systems",
                "An illustrated guide to everyday algorithms and decision making.",
                Category.BOOKS, 2024, "non-fiction");
        static final Item FREQUENCY = item("41000000-0000-4000-8000-00000000000a",
                "Midnight Frequency",
                "An album of late-night electronic instrumentals.",
                Category.AUDIO, 2022, "electronic");
        static final Item GARDEN = item("41000000-0000-4000-8000-00000000000b",
                "The Clockwork Garden",
                "A gentle puzzle game where mechanical flowers grow in sequence.",
                Category.GAMES, 2024, "puzzle", "cozy");
        static final Item RIVER = item("41000000-0000-4000-8000-00000000000c",
                "River of Dust",
                "A historical drama about a family crossing a desert during a drought.",
                Category.MOVIES, 2016, "drama", "historical");
        static final Item STARS = item("41000000-0000-4000-8000-00000000000d",
                "Counting the Stars",
                "A beginner's guide to astronomy and the night sky.",
                Category.BOOKS, 2021, "science", "non-fiction");
        static final Item KITCHEN = item("41000000-0000-4000-8000-00000000000e",
                "The Fermentation Kitchen",
                "A practical cookbook about pickles, kimchi, and sourdough.",
                Category.BOOKS, 2023, "cooking");
        static final Item CODE = item("41000000-0000-4000-8000-00000000000f",
                "Silent Code",
                "A thriller series about a cryptographer uncovering a government leak.",
                Category.SERIES, 2024, "thriller");
        static final Item BIRDS = item("41000000-0000-4000-8000-000000000010",
                "Birds of the Wetlands",
                "A nature documentary about migratory birds and coastal marshes.",
                Category.DOCUMENTARIES, 2020, "nature");
        static final Item LOOP = item("41000000-0000-4000-8000-000000000011",
                "Loop Theory",
                "A concept album blending jazz and electronic rhythms.",
                Category.AUDIO, 2023, "jazz", "electronic");
        static final Item MUSEUM = item("41000000-0000-4000-8000-000000000012",
                "Night at the Museum of Glass",
                "A mystery game set in a gallery after closing time.",
                Category.GAMES, 2022, "mystery", "puzzle");
        static final Item FROST = item("41000000-0000-4000-8000-000000000013",
                "Frostline",
                "A survival film about climbers trapped by an avalanche.",
                Category.MOVIES, 2023, "survival", "thriller");
        static final Item THREAD = item("41000000-0000-4000-8000-000000000014",
                "The Invisible Thread",
                "A novel exploring friendship and grief across two generations.",
                Category.BOOKS, 2020, "literary", "drama");

        static final List<Item> ALL = List.of(
                LANTERN, DEEP, SIGNAL, ORBIT, QUIET, OSLO, CINEMA, SALT, SYSTEMS,
                FREQUENCY, GARDEN, RIVER, STARS, KITCHEN, CODE, BIRDS, LOOP, MUSEUM,
                FROST, THREAD);

        private Items() {
        }

        private static Item item(
                String id, String title, String description,
                Category category, int year, String... tags) {
            return new Item(
                    UUID.fromString(id), title, description, category, year,
                    List.of(tags));
        }
    }

    static final class Queries {

        static final Query EXACT_TITLE =
                new Query("Lantern Harbor", null, Set.of(Items.LANTERN.id()));
        static final Query PARTIAL_TITLE =
                new Query("Lantern", null, Set.of(Items.LANTERN.id()));
        static final Query LOW_INFORMATION =
                new Query("the", null, Set.of());

        private Queries() {
        }
    }
}

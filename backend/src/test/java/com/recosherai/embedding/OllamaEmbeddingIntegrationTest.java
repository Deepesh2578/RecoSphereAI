package com.recosherai.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.recosherai.embedding.persistence.CatalogEmbeddingRepository;
import com.recosherai.embedding.persistence.EmbeddingStatus;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.embedding.service.CatalogEmbeddingService;
import com.recosherai.embedding.service.EmbeddingRunResult;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class OllamaEmbeddingIntegrationTest {

    private static final UUID CATEGORY_ID =
            UUID.fromString("cccccccc-0000-4000-8000-000000000001");
    private static final UUID ITEM_ID =
            UUID.fromString("cccccccc-0000-4000-8000-000000000002");
    private static final String OLLAMA_BASE_URL = System.getenv()
            .getOrDefault("OLLAMA_BASE_URL", "http://127.0.0.1:11434");

    private static boolean ollamaAvailable;

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_ollama_test")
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
    private EmbeddingProvider provider;

    @Autowired
    private CatalogEmbeddingService embeddingService;

    @Autowired
    private CatalogEmbeddingRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void realOllamaReturnsValidatedVectors() {
        assumeOllama();

        List<float[]> vectors = provider.embedBatch(List.of(
                "RecoSphereAI integration test: a science fiction film",
                "RecoSphereAI integration test: a mystery novel"));

        assertThat(vectors).hasSize(2);
        for (float[] vector : vectors) {
            assertThat(vector).hasSize(768);
            double squaredNorm = 0.0;
            for (float component : vector) {
                assertThat(Float.isFinite(component)).isTrue();
                squaredNorm += (double) component * component;
            }
            assertThat(Math.sqrt(squaredNorm)).isCloseTo(1.0, within(0.02));
        }
    }

    @Test
    void serviceEmbedsPersistsSkipsAndReembedsChangedContent() {
        assumeOllama();
        seedCatalogItem();

        EmbeddingRunResult first = embeddingService.run(10, false, false);
        assertThat(first.embedded()).isEqualTo(1);
        assertThat(first.failed()).isZero();

        var stored = repository.find(ITEM_ID, EmbeddingTestFixtures.MODEL,
                EmbeddingTestFixtures.MODEL_VERSION).orElseThrow();
        assertThat(stored.status()).isEqualTo(EmbeddingStatus.READY);
        assertThat(stored.dimensions()).isEqualTo(768);
        assertThat(stored.contentHash()).hasSize(64);
        assertThat(jdbc.queryForObject("""
                SELECT vector_dims(embedding) FROM catalog_item_embeddings
                WHERE catalog_item_id = ?
                """, Integer.class, ITEM_ID)).isEqualTo(768);
        assertThat(repository.findVectorLiteral(ITEM_ID,
                EmbeddingTestFixtures.MODEL, EmbeddingTestFixtures.MODEL_VERSION)).isPresent();

        EmbeddingRunResult repeat = embeddingService.run(10, false, false);
        assertThat(repeat.embedded()).isZero();
        assertThat(repeat.skipped()).isEqualTo(1);

        jdbc.update("""
                UPDATE catalog_items SET title = 'Embedding Item Changed',
                    updated_at = now() WHERE id = ?
                """, ITEM_ID);

        EmbeddingRunResult changed = embeddingService.run(10, false, false);
        assertThat(changed.embedded()).isEqualTo(1);
        assertThat(changed.failed()).isZero();

        var updated = repository.find(ITEM_ID, EmbeddingTestFixtures.MODEL,
                EmbeddingTestFixtures.MODEL_VERSION).orElseThrow();
        assertThat(updated.status()).isEqualTo(EmbeddingStatus.READY);
        assertThat(updated.contentHash()).isNotEqualTo(stored.contentHash());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM catalog_item_embeddings
                WHERE catalog_item_id = ?
                """, Integer.class, ITEM_ID)).isEqualTo(1);
    }

    private void seedCatalogItem() {
        jdbc.update("""
                INSERT INTO categories (id, slug, name, description)
                VALUES (?, 'ollama-category', 'Ollama Category', 'Test category')
                ON CONFLICT (slug) DO NOTHING
                """, CATEGORY_ID);
        jdbc.update("""
                INSERT INTO catalog_items
                    (id, title, description, category_id, release_year, active)
                VALUES (?, 'Embedding Item', 'A local embedding integration test', ?, 2024, true)
                ON CONFLICT (id) DO NOTHING
                """, ITEM_ID, CATEGORY_ID);
        jdbc.update("""
                INSERT INTO catalog_item_tags (catalog_item_id, tag)
                VALUES (?, 'integration') ON CONFLICT DO NOTHING
                """, ITEM_ID);
    }

    private static void assumeOllama() {
        assumeTrue(ollamaAvailable,
                "Ollama or nomic-embed-text:v1.5 is unavailable; integration test skipped");
    }

    private static org.assertj.core.data.Offset<Double> within(double value) {
        return org.assertj.core.data.Offset.offset(value);
    }
}

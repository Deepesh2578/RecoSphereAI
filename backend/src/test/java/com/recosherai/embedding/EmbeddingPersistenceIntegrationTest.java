package com.recosherai.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.input.EmbeddingInputBuilder;
import com.recosherai.embedding.persistence.CatalogEmbeddingRepository;
import com.recosherai.embedding.persistence.EmbeddingStatus;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.embedding.provider.EmbeddingProviderException;
import com.recosherai.embedding.service.CatalogEmbeddingCandidateReader;
import com.recosherai.embedding.service.CatalogEmbeddingService;
import com.recosherai.embedding.service.EmbeddingRunResult;
import com.recosherai.embedding.service.EmbeddingStatusSummary;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class EmbeddingPersistenceIntegrationTest {

    private static final String MODEL = EmbeddingTestFixtures.MODEL;
    private static final String VERSION = EmbeddingTestFixtures.MODEL_VERSION;
    private static final UUID CATEGORY_ID =
            UUID.fromString("bbbbbbbb-0000-4000-8000-000000000001");
    private static final UUID ITEM_ID =
            UUID.fromString("bbbbbbbb-0000-4000-8000-000000000002");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_embedding_test")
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
    private CatalogEmbeddingRepository repository;

    @Autowired
    private CatalogEmbeddingCandidateReader candidateReader;

    @Autowired
    private EmbeddingInputBuilder inputBuilder;

    @Autowired
    private EmbeddingProperties properties;

    @BeforeEach
    void seedCatalogItem() {
        jdbc.update("""
                INSERT INTO categories (id, slug, name, description)
                VALUES (?, 'embedding-category', 'Embedding Category', 'Test category')
                ON CONFLICT (slug) DO NOTHING
                """, CATEGORY_ID);
        jdbc.update("""
                INSERT INTO catalog_items
                    (id, title, description, category_id, release_year, active)
                VALUES (?, 'Embedding Item', 'Deterministic test description', ?, 2024, true)
                ON CONFLICT (id) DO NOTHING
                """, ITEM_ID, CATEGORY_ID);
        jdbc.update("""
                INSERT INTO catalog_item_tags (catalog_item_id, tag)
                VALUES (?, 'test-tag') ON CONFLICT DO NOTHING
                """, ITEM_ID);
    }

    @Test
    void migrationCreatesVectorEmbeddingTable() {
        assertThat(jdbc.queryForObject(
                "SELECT to_regclass('public.catalog_item_embeddings')::text", String.class))
                .isEqualTo("catalog_item_embeddings");

        assertThat(jdbc.queryForObject("""
                SELECT udt_name FROM information_schema.columns
                WHERE table_name = 'catalog_item_embeddings' AND column_name = 'embedding'
                """, String.class)).isEqualTo("vector");

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class))
                .isGreaterThanOrEqualTo(4);
    }

    @Test
    void storesAndRetrievesAValidVector() {
        String hash = "a".repeat(64);
        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, hash, EmbeddingTestFixtures.vector(0.1f));

        var stored = repository.find(ITEM_ID, MODEL, VERSION).orElseThrow();
        assertThat(stored.status()).isEqualTo(EmbeddingStatus.READY);
        assertThat(stored.dimensions()).isEqualTo(768);
        assertThat(stored.contentHash()).isEqualTo(hash);
        assertThat(stored.failureReason()).isNull();

        assertThat(jdbc.queryForObject("""
                SELECT vector_dims(embedding) FROM catalog_item_embeddings
                WHERE catalog_item_id = ?
                """, Integer.class, ITEM_ID)).isEqualTo(768);

        assertThat(repository.findVectorLiteral(ITEM_ID, MODEL, VERSION))
                .isPresent()
                .get()
                .asString()
                .startsWith("[")
                .contains(",");
    }

    @Test
    void upsertPreventsDuplicateRowsForTheSameItemModelAndVersion() {
        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, "a".repeat(64),
                EmbeddingTestFixtures.vector(0.1f));
        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, "b".repeat(64),
                EmbeddingTestFixtures.vector(0.2f));

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM catalog_item_embeddings
                WHERE catalog_item_id = ? AND model = ? AND model_version = ?
                """, Integer.class, ITEM_ID, MODEL, VERSION)).isEqualTo(1);

        assertThat(repository.find(ITEM_ID, MODEL, VERSION).orElseThrow().contentHash())
                .isEqualTo("b".repeat(64));
    }

    @Test
    void databaseRejectsASecondRowForTheSameItemModelAndVersion() {
        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, "a".repeat(64),
                EmbeddingTestFixtures.vector(0.1f));

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO catalog_item_embeddings
                    (catalog_item_id, model, model_version, dimensions,
                     content_hash, embedding, status)
                VALUES (?, ?, ?, 768, ?, CAST(? AS vector), 'READY')
                """,
                ITEM_ID, MODEL, VERSION, "b".repeat(64),
                literal(EmbeddingTestFixtures.vector(0.2f))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void failureDoesNotOverwriteAReadyVector() {
        String hash = "c".repeat(64);
        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, hash, EmbeddingTestFixtures.vector(0.1f));
        String literalBefore = repository.findVectorLiteral(ITEM_ID, MODEL, VERSION).orElseThrow();

        repository.recordFailure(ITEM_ID, MODEL, VERSION, 768, "provider down");

        var stored = repository.find(ITEM_ID, MODEL, VERSION).orElseThrow();
        assertThat(stored.status()).isEqualTo(EmbeddingStatus.READY);
        assertThat(stored.contentHash()).isEqualTo(hash);
        assertThat(stored.failureReason()).isNull();
        assertThat(repository.findVectorLiteral(ITEM_ID, MODEL, VERSION).orElseThrow())
                .isEqualTo(literalBefore);
    }

    @Test
    void failedRowBecomesReadyAfterASuccessfulGeneration() {
        repository.recordFailure(ITEM_ID, MODEL, VERSION, 768, "first attempt failed");

        var failed = repository.find(ITEM_ID, MODEL, VERSION).orElseThrow();
        assertThat(failed.status()).isEqualTo(EmbeddingStatus.FAILED);
        assertThat(failed.contentHash()).isNull();
        assertThat(failed.failureReason()).isEqualTo("first attempt failed");
        assertThat(repository.findVectorLiteral(ITEM_ID, MODEL, VERSION)).isEmpty();

        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, "d".repeat(64),
                EmbeddingTestFixtures.vector(0.3f));

        var ready = repository.find(ITEM_ID, MODEL, VERSION).orElseThrow();
        assertThat(ready.status()).isEqualTo(EmbeddingStatus.READY);
        assertThat(ready.contentHash()).isEqualTo("d".repeat(64));
        assertThat(ready.failureReason()).isNull();
    }

    @Test
    void deletingAnItemCascadesToItsEmbedding() {
        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, "e".repeat(64),
                EmbeddingTestFixtures.vector(0.1f));

        jdbc.update("DELETE FROM catalog_items WHERE id = ?", ITEM_ID);

        assertThat(repository.find(ITEM_ID, MODEL, VERSION)).isEmpty();
    }

    @Test
    void failingProviderRunCannotCorruptAnExistingReadyEmbedding() {
        String hash = "f".repeat(64);
        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, hash, EmbeddingTestFixtures.vector(0.1f));
        String literalBefore = repository.findVectorLiteral(ITEM_ID, MODEL, VERSION).orElseThrow();

        CatalogEmbeddingService service = new CatalogEmbeddingService(
                candidateReader,
                repository,
                new FailingProvider(),
                inputBuilder,
                properties);

        EmbeddingRunResult result = service.run(10, false, true);

        assertThat(result.failed()).isEqualTo(1);
        assertThat(result.embedded()).isZero();

        var stored = repository.find(ITEM_ID, MODEL, VERSION).orElseThrow();
        assertThat(stored.status()).isEqualTo(EmbeddingStatus.READY);
        assertThat(stored.contentHash()).isEqualTo(hash);
        assertThat(repository.findVectorLiteral(ITEM_ID, MODEL, VERSION).orElseThrow())
                .isEqualTo(literalBefore);
    }

    @Test
    void summaryCountsPersistedEmbeddings() {
        repository.upsertReady(
                ITEM_ID, MODEL, VERSION, 768, "a".repeat(64),
                EmbeddingTestFixtures.vector(0.1f));

        CatalogEmbeddingService service = new CatalogEmbeddingService(
                candidateReader, repository, new StaticProvider(), inputBuilder, properties);
        EmbeddingStatusSummary summary = service.summary();

        assertThat(summary.ready()).isGreaterThanOrEqualTo(1);
        assertThat(summary.totalCatalogItems()).isGreaterThanOrEqualTo(1);
        assertThat(summary.missing()).isGreaterThanOrEqualTo(0);
    }

    private static String literal(float[] vector) {
        StringBuilder builder = new StringBuilder("[");
        for (int index = 0; index < vector.length; index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(Float.toString(vector[index]));
        }
        return builder.append(']').toString();
    }

    private static final class FailingProvider implements EmbeddingProvider {

        private final EmbeddingModelDescriptor descriptor = new EmbeddingModelDescriptor(
                MODEL, VERSION, MODEL + ":" + VERSION, 768, 16, 6000);

        @Override
        public List<float[]> embedBatch(List<String> inputs) {
            throw new EmbeddingProviderException("simulated provider outage");
        }

        @Override
        public EmbeddingModelDescriptor descriptor() {
            return descriptor;
        }
    }

    private static final class StaticProvider implements EmbeddingProvider {

        private final EmbeddingModelDescriptor descriptor = new EmbeddingModelDescriptor(
                MODEL, VERSION, MODEL + ":" + VERSION, 768, 16, 6000);

        @Override
        public List<float[]> embedBatch(List<String> inputs) {
            return inputs.stream()
                    .map(input -> EmbeddingTestFixtures.vector(0.1f))
                    .toList();
        }

        @Override
        public EmbeddingModelDescriptor descriptor() {
            return descriptor;
        }
    }
}

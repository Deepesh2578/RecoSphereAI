package com.recosherai.evaluation;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.repository.CategoryRepository;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.recommendation.config.CollaborativeProperties;
import com.recosherai.recommendation.config.HybridProperties;
import com.recosherai.recommendation.config.RecommendationProperties;

/**
 * Shared Testcontainers database and real-service wiring for Phase 9
 * integration tests. Subclasses add {@code @SpringBootTest},
 * {@code @Testcontainers}, and {@code @Transactional}; data is rolled back.
 */
abstract class AbstractEvaluationIntegrationTest {

    /**
     * Singleton container shared by every Phase 9 integration class. It is
     * started lazily from the dynamic property source so the
     * {@code disabledWithoutDocker} extension can skip tests before Docker is
     * touched. Testcontainers' Ryuk process removes it at JVM shutdown.
     */
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_phase9_eval")
            .withUsername("recosphere")
            .withPassword("test-password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        if (!POSTGRES.isRunning()) {
            POSTGRES.start();
        }
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
    }

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CatalogItemRepository catalogItems;

    @Autowired
    CategoryRepository categories;

    @Autowired
    EmbeddingProperties embeddingProperties;

    @Autowired
    RecommendationProperties recommendationProperties;

    @Autowired
    CollaborativeProperties collaborativeProperties;

    @Autowired
    HybridProperties hybridProperties;

    EvaluationHarness harness() {
        return new EvaluationHarness(
                jdbc,
                catalogItems,
                categories,
                new DeterministicEmbeddingProvider(
                        embeddingProperties.model(),
                        embeddingProperties.modelVersion(),
                        embeddingProperties.dimensions()),
                embeddingProperties,
                recommendationProperties,
                collaborativeProperties,
                hybridProperties);
    }
}

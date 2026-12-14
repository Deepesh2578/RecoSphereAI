package com.recosherai.recommendation.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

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

import com.recosherai.identity.persistence.PositiveSeed;

/**
 * Verifies the privacy-critical semantics of the on-demand item-item baseline:
 * support comes from two or more <em>other</em> users, DISLIKE is never
 * positive, and results are aggregate only.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class JdbcCollaborativeCandidateRepositoryIntegrationTest {

    private static final UUID CATEGORY = uuid("30000000-0000-4000-8000-000000000001");
    private static final UUID SEED = uuid("40000000-0000-4000-8000-000000000001");
    private static final UUID SHARED = uuid("40000000-0000-4000-8000-000000000002");
    private static final UUID ONE_USER_ONLY = uuid("40000000-0000-4000-8000-000000000003");
    private static final UUID DISLIKED = uuid("40000000-0000-4000-8000-000000000004");
    private static final UUID SAVED_ONLY = uuid("40000000-0000-4000-8000-000000000005");
    private static final UUID INACTIVE = uuid("40000000-0000-4000-8000-000000000006");
    private static final UUID EXCLUDED = uuid("40000000-0000-4000-8000-000000000007");

    private static final UUID REQUESTER = uuid("50000000-0000-4000-8000-000000000000");
    private static final UUID U1 = uuid("50000000-0000-4000-8000-000000000001");
    private static final UUID U2 = uuid("50000000-0000-4000-8000-000000000002");
    private static final UUID U3 = uuid("50000000-0000-4000-8000-000000000003");

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg17"))
            .withDatabaseName("recosphere_collaborative_test")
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

    private JdbcCollaborativeCandidateRepository repository;

    @BeforeEach
    void setUp() {
        repository = new JdbcCollaborativeCandidateRepository(jdbc);
        jdbc.update("""
                INSERT INTO categories (id, slug, name)
                VALUES (?, 'movies', 'Movies')
                """, CATEGORY);
        insertItem(SEED, true);
        insertItem(SHARED, true);
        insertItem(ONE_USER_ONLY, true);
        insertItem(DISLIKED, true);
        insertItem(SAVED_ONLY, true);
        insertItem(INACTIVE, false);
        insertItem(EXCLUDED, true);
        insertUser(REQUESTER, "requester");
        insertUser(U1, "other_one");
        insertUser(U2, "other_two");
        insertUser(U3, "other_three");
    }

    @Test
    void supportRequiresTwoOtherUsersAndExcludesTheRequester() {
        feedback(REQUESTER, SEED, "LIKE", false);
        feedback(REQUESTER, ONE_USER_ONLY, "LIKE", false);
        feedback(U1, SEED, "LIKE", false);
        feedback(U1, ONE_USER_ONLY, "LIKE", false);
        feedback(U1, SHARED, "LIKE", false);
        feedback(U2, SEED, "LIKE", false);
        feedback(U2, SHARED, "LIKE", false);

        List<CollaborativeCandidateRow> rows = repository.findCandidates(
                REQUESTER, List.of(new PositiveSeed(SEED, true, false)),
                List.of(), 0.50, 2, 100, 2);

        assertThat(rows).extracting(CollaborativeCandidateRow::id)
                .containsExactly(SHARED);
        CollaborativeCandidateRow shared = rows.getFirst();
        assertThat(shared.support()).isEqualTo(2);
        assertThat(shared.rawScore()).isBetween(0.0, 1.0);
    }

    @Test
    void aSingleOtherUserIsNotEnoughEvenIfTheRequesterCoOccurs() {
        // Without requester exclusion this would look like support=2.
        feedback(REQUESTER, SEED, "LIKE", false);
        feedback(REQUESTER, ONE_USER_ONLY, "LIKE", false);
        feedback(U1, SEED, "LIKE", false);
        feedback(U1, ONE_USER_ONLY, "LIKE", false);

        assertThat(repository.findCandidates(
                REQUESTER, List.of(new PositiveSeed(SEED, true, false)),
                List.of(), 0.50, 2, 100, 2)).isEmpty();
    }

    @Test
    void dislikesAreNeverPositiveEvidence() {
        feedback(REQUESTER, SEED, "LIKE", false);
        feedback(U1, SEED, "LIKE", false);
        feedback(U2, SEED, "LIKE", false);
        feedback(U1, DISLIKED, "DISLIKE", false);
        feedback(U2, DISLIKED, "DISLIKE", false);

        List<CollaborativeCandidateRow> rows = repository.findCandidates(
                REQUESTER, List.of(new PositiveSeed(SEED, true, false)),
                List.of(), 0.50, 2, 100, 2);

        assertThat(rows).isEmpty();
    }

    @Test
    void savedOnlyFeedbackIsPositiveAndSeedWeightIsApplied() {
        feedback(REQUESTER, SEED, null, true);
        feedback(U1, SEED, null, true);
        feedback(U1, SAVED_ONLY, null, true);
        feedback(U2, SEED, null, true);
        feedback(U2, SAVED_ONLY, null, true);

        List<CollaborativeCandidateRow> rows = repository.findCandidates(
                REQUESTER, List.of(new PositiveSeed(SEED, false, true)),
                List.of(), 0.50, 2, 100, 2);

        assertThat(rows).extracting(CollaborativeCandidateRow::id)
                .containsExactly(SAVED_ONLY);
        assertThat(rows.getFirst().support()).isEqualTo(2);
    }

    @Test
    void excludedInactiveAndUnsupportedCandidatesAreNotReturned() {
        feedback(REQUESTER, SEED, "LIKE", false);
        feedback(U1, SEED, "LIKE", false);
        feedback(U2, SEED, "LIKE", false);
        feedback(U1, INACTIVE, "LIKE", false);
        feedback(U2, INACTIVE, "LIKE", false);
        feedback(U1, EXCLUDED, "LIKE", false);
        feedback(U2, EXCLUDED, "LIKE", false);

        List<CollaborativeCandidateRow> rows = repository.findCandidates(
                REQUESTER, List.of(new PositiveSeed(SEED, true, false)),
                List.of(EXCLUDED), 0.50, 2, 100, 2);

        assertThat(rows).isEmpty();
    }

    @Test
    void emptySeedsShortCircuitAndInvalidSupportIsRejected() {
        assertThat(repository.findCandidates(
                REQUESTER, List.of(), List.of(), 0.50, 2, 100, 2)).isEmpty();

        assertThatThrownBy(() -> repository.findCandidates(
                REQUESTER, List.of(new PositiveSeed(SEED, true, false)),
                List.of(), 0.50, 1, 100, 2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("privacy");
    }

    @Test
    void candidateLimitBoundsTheResultSize() {
        feedback(REQUESTER, SEED, "LIKE", false);
        for (UUID candidate : List.of(SHARED, ONE_USER_ONLY, SAVED_ONLY)) {
            feedback(U1, SEED, "LIKE", false);
            feedback(U2, SEED, "LIKE", false);
            feedback(U1, candidate, "LIKE", false);
            feedback(U2, candidate, "LIKE", false);
        }

        List<CollaborativeCandidateRow> rows = repository.findCandidates(
                REQUESTER, List.of(new PositiveSeed(SEED, true, false)),
                List.of(), 0.50, 2, 2, 2);

        assertThat(rows).hasSize(2);
    }

    private void insertItem(UUID id, boolean active) {
        jdbc.update("""
                INSERT INTO catalog_items
                    (id, title, description, category_id, release_year, active)
                VALUES (?, ?, ?, ?, 2024, ?)
                """, id, "Item " + id, "Item " + id, CATEGORY, active);
    }

    private void insertUser(UUID id, String username) {
        jdbc.update("""
                INSERT INTO users (id, username, password_hash, role, enabled)
                VALUES (?, ?, '$2a$12$abcdefghijklmnopqrstuv', 'USER', true)
                """, id, username);
    }

    private void feedback(UUID userId, UUID itemId, String sentiment, boolean saved) {
        jdbc.update("""
                INSERT INTO user_item_feedback
                    (user_id, catalog_item_id, sentiment, saved)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id, catalog_item_id) DO UPDATE SET
                    sentiment = EXCLUDED.sentiment,
                    saved = EXCLUDED.saved
                """, userId, itemId, sentiment, saved);
    }

    private static UUID uuid(String value) {
        return UUID.fromString(value);
    }
}

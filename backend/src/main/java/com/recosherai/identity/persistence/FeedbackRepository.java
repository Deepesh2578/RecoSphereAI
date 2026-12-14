package com.recosherai.identity.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class FeedbackRepository {

    private static final String COLUMNS =
            "catalog_item_id, sentiment, saved, created_at, updated_at";

    private final JdbcTemplate jdbc;

    public FeedbackRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<StoredFeedback> findByUserId(UUID userId) {
        return findByUserId(userId, Integer.MAX_VALUE);
    }

    public List<StoredFeedback> findByUserId(UUID userId, int limit) {
        return jdbc.query(
                "SELECT " + COLUMNS + " FROM user_item_feedback "
                        + "WHERE user_id = ? ORDER BY updated_at DESC, catalog_item_id ASC "
                        + "LIMIT ?",
                this::map,
                userId,
                limit);
    }

    public Optional<StoredFeedback> find(UUID userId, UUID itemId) {
        List<StoredFeedback> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM user_item_feedback "
                        + "WHERE user_id = ? AND catalog_item_id = ?",
                this::map,
                userId,
                itemId);
        return rows.stream().findFirst();
    }

    public void like(UUID userId, UUID itemId) {
        jdbc.update(
                """
                INSERT INTO user_item_feedback (user_id, catalog_item_id, sentiment, saved)
                VALUES (?, ?, 'LIKE', false)
                ON CONFLICT (user_id, catalog_item_id) DO UPDATE
                    SET sentiment = 'LIKE',
                        updated_at = now()
                """,
                userId,
                itemId);
    }

    /**
     * A dislike is negative evidence. It clears the saved flag so one item can
     * never simultaneously count as a positive and a negative preference.
     */
    public void dislike(UUID userId, UUID itemId) {
        jdbc.update(
                """
                INSERT INTO user_item_feedback (user_id, catalog_item_id, sentiment, saved)
                VALUES (?, ?, 'DISLIKE', false)
                ON CONFLICT (user_id, catalog_item_id) DO UPDATE
                    SET sentiment = 'DISLIKE',
                        saved = false,
                        updated_at = now()
                """,
                userId,
                itemId);
    }

    public void save(UUID userId, UUID itemId) {
        jdbc.update(
                """
                INSERT INTO user_item_feedback (user_id, catalog_item_id, sentiment, saved)
                VALUES (?, ?, NULL, true)
                ON CONFLICT (user_id, catalog_item_id) DO UPDATE
                    SET saved = true,
                        sentiment = NULL,
                        updated_at = now()
                """,
                userId,
                itemId);
    }

    public boolean remove(UUID userId, UUID itemId) {
        return jdbc.update(
                "DELETE FROM user_item_feedback WHERE user_id = ? AND catalog_item_id = ?",
                userId,
                itemId) > 0;
    }

    public List<UUID> findPositiveItemIds(UUID userId, int limit) {
        return jdbc.query(
                """
                SELECT catalog_item_id
                FROM user_item_feedback
                WHERE user_id = ?
                  AND (sentiment = 'LIKE' OR saved = true)
                ORDER BY updated_at DESC, catalog_item_id ASC
                LIMIT ?
                """,
                (resultSet, rowNumber) -> resultSet.getObject(1, UUID.class),
                userId,
                limit);
    }

    /**
     * Positive seeds with their original signal type. Collaborative weighting
     * uses {@code liked} versus saved-only, but never treats DISLIKE as
     * positive.
     */
    public List<PositiveSeed> findPositiveSeeds(UUID userId, int limit) {
        return jdbc.query(
                """
                SELECT catalog_item_id, sentiment, saved
                FROM user_item_feedback
                WHERE user_id = ?
                  AND (sentiment = 'LIKE' OR saved = true)
                ORDER BY updated_at DESC, catalog_item_id ASC
                LIMIT ?
                """,
                (resultSet, rowNumber) -> new PositiveSeed(
                        resultSet.getObject("catalog_item_id", UUID.class),
                        "LIKE".equals(resultSet.getString("sentiment")),
                        resultSet.getBoolean("saved")),
                userId,
                limit);
    }

    /**
     * Total positive explicit-feedback rows across all users. Used as a bounded
     * guard before running the collaborative self-join.
     */
    public long countPositiveFeedback() {
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM user_item_feedback "
                        + "WHERE sentiment = 'LIKE' OR saved = true",
                Long.class);
        return count == null ? 0L : count;
    }

    public List<UUID> findNegativeItemIds(UUID userId, int limit) {
        return jdbc.query(
                """
                SELECT catalog_item_id
                FROM user_item_feedback
                WHERE user_id = ? AND sentiment = 'DISLIKE'
                ORDER BY updated_at DESC, catalog_item_id ASC
                LIMIT ?
                """,
                (resultSet, rowNumber) -> resultSet.getObject(1, UUID.class),
                userId,
                limit);
    }

    /**
     * Every item with any explicit feedback. Used to keep already liked,
     * disliked, or saved items out of the recommendation list.
     */
    public List<UUID> findEngagedItemIds(UUID userId, int limit) {
        return jdbc.query(
                """
                SELECT catalog_item_id
                FROM user_item_feedback
                WHERE user_id = ?
                ORDER BY updated_at DESC, catalog_item_id ASC
                LIMIT ?
                """,
                (resultSet, rowNumber) -> resultSet.getObject(1, UUID.class),
                userId,
                limit);
    }

    public long countByUserId(UUID userId) {
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM user_item_feedback WHERE user_id = ?",
                Long.class,
                userId);
        return count == null ? 0L : count;
    }

    public long countPositiveByUserId(UUID userId) {
        Long count = jdbc.queryForObject(
                """
                SELECT count(*) FROM user_item_feedback
                WHERE user_id = ? AND (sentiment = 'LIKE' OR saved = true)
                """,
                Long.class,
                userId);
        return count == null ? 0L : count;
    }

    public long countNegativeByUserId(UUID userId) {
        Long count = jdbc.queryForObject(
                """
                SELECT count(*) FROM user_item_feedback
                WHERE user_id = ? AND sentiment = 'DISLIKE'
                """,
                Long.class,
                userId);
        return count == null ? 0L : count;
    }

    private StoredFeedback map(ResultSet resultSet, int rowNumber) throws SQLException {
        return new StoredFeedback(
                resultSet.getObject("catalog_item_id", UUID.class),
                resultSet.getString("sentiment"),
                resultSet.getBoolean("saved"),
                resultSet.getTimestamp("created_at").toInstant(),
                resultSet.getTimestamp("updated_at").toInstant());
    }
}

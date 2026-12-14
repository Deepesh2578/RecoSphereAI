package com.recosherai.identity.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PreferenceRepository {

    private final JdbcTemplate jdbc;

    public PreferenceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> findTextPreference(UUID userId) {
        List<String> rows = jdbc.query(
                "SELECT text_preference FROM user_preferences WHERE user_id = ?",
                (resultSet, rowNumber) -> resultSet.getString("text_preference"),
                userId);
        return rows.stream().filter(java.util.Objects::nonNull).findFirst();
    }

    public List<CategoryRef> findCategories(UUID userId) {
        return jdbc.query(
                """
                SELECT c.id, c.slug, c.name
                FROM user_preferred_categories p
                JOIN categories c ON c.id = p.category_id
                WHERE p.user_id = ?
                ORDER BY c.name ASC, c.slug ASC
                """,
                (resultSet, rowNumber) -> new CategoryRef(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("slug"),
                        resultSet.getString("name")),
                userId);
    }

    public void upsertTextPreference(UUID userId, String textPreference) {
        jdbc.update(
                """
                INSERT INTO user_preferences (user_id, text_preference)
                VALUES (?, ?)
                ON CONFLICT (user_id) DO UPDATE
                    SET text_preference = EXCLUDED.text_preference,
                        updated_at = now()
                """,
                userId,
                textPreference);
    }

    public void replaceCategories(UUID userId, List<UUID> categoryIds) {
        jdbc.update("DELETE FROM user_preferred_categories WHERE user_id = ?", userId);
        for (UUID categoryId : categoryIds) {
            jdbc.update(
                    """
                    INSERT INTO user_preferred_categories (user_id, category_id)
                    VALUES (?, ?)
                    ON CONFLICT (user_id, category_id) DO NOTHING
                    """,
                    userId,
                    categoryId);
        }
    }

    public void clear(UUID userId) {
        jdbc.update("DELETE FROM user_preferred_categories WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM user_preferences WHERE user_id = ?", userId);
    }

    public Instant findUpdatedAt(UUID userId) {
        java.sql.Timestamp value = jdbc.queryForObject(
                """
                SELECT max(value) FROM (
                    SELECT updated_at AS value
                    FROM user_preferences WHERE user_id = ?
                    UNION ALL
                    SELECT updated_at AS value
                    FROM user_item_feedback WHERE user_id = ?
                    UNION ALL
                    SELECT max(created_at) AS value
                    FROM user_preferred_categories WHERE user_id = ?
                ) activity
                """,
                java.sql.Timestamp.class,
                userId,
                userId,
                userId);
        return value == null ? null : value.toInstant();
    }
}

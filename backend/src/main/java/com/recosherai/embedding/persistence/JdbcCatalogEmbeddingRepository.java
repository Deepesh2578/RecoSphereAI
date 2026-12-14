package com.recosherai.embedding.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcCatalogEmbeddingRepository implements CatalogEmbeddingRepository {

    private static final RowMapper<StoredEmbedding> ROW_MAPPER =
            JdbcCatalogEmbeddingRepository::mapRow;

    private final JdbcTemplate jdbc;

    public JdbcCatalogEmbeddingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<StoredEmbedding> find(
            UUID catalogItemId, String model, String modelVersion) {
        List<StoredEmbedding> rows = jdbc.query("""
                SELECT catalog_item_id, model, model_version, dimensions,
                       content_hash, status, failure_reason, created_at, updated_at
                FROM catalog_item_embeddings
                WHERE catalog_item_id = ? AND model = ? AND model_version = ?
                """, ROW_MAPPER, catalogItemId, model, modelVersion);
        return rows.stream().findFirst();
    }

    @Override
    public void upsertReady(
            UUID catalogItemId,
            String model,
            String modelVersion,
            int dimensions,
            String contentHash,
            float[] vector) {
        jdbc.update("""
                INSERT INTO catalog_item_embeddings
                    (catalog_item_id, model, model_version, dimensions,
                     content_hash, embedding, status, failure_reason)
                VALUES (?, ?, ?, ?, ?, CAST(? AS vector), 'READY', NULL)
                ON CONFLICT (catalog_item_id, model, model_version)
                DO UPDATE SET
                    dimensions = EXCLUDED.dimensions,
                    content_hash = EXCLUDED.content_hash,
                    embedding = EXCLUDED.embedding,
                    status = 'READY',
                    failure_reason = NULL,
                    updated_at = now()
                """,
                catalogItemId,
                model,
                modelVersion,
                dimensions,
                contentHash,
                toVectorLiteral(vector));
    }

    @Override
    public void recordFailure(
            UUID catalogItemId,
            String model,
            String modelVersion,
            int dimensions,
            String failureReason) {
        jdbc.update("""
                INSERT INTO catalog_item_embeddings
                    (catalog_item_id, model, model_version, dimensions,
                     content_hash, embedding, status, failure_reason)
                VALUES (?, ?, ?, ?, NULL, NULL, 'FAILED', ?)
                ON CONFLICT (catalog_item_id, model, model_version)
                DO UPDATE SET
                    dimensions = EXCLUDED.dimensions,
                    status = 'FAILED',
                    failure_reason = EXCLUDED.failure_reason,
                    updated_at = now()
                WHERE catalog_item_embeddings.status <> 'READY'
                """,
                catalogItemId,
                model,
                modelVersion,
                dimensions,
                truncate(failureReason, 500));
    }

    @Override
    public long countByStatus(String model, String modelVersion, EmbeddingStatus status) {
        Long count = jdbc.queryForObject("""
                SELECT count(*)
                FROM catalog_item_embeddings
                WHERE model = ? AND model_version = ? AND status = ?
                """, Long.class, model, modelVersion, status.name());
        return count == null ? 0 : count;
    }

    @Override
    public long countCatalogItems(boolean activeOnly) {
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM catalog_items" + (activeOnly ? " WHERE active" : ""),
                Long.class);
        return count == null ? 0 : count;
    }

    @Override
    public void delete(UUID catalogItemId, String model, String modelVersion) {
        jdbc.update("""
                DELETE FROM catalog_item_embeddings
                WHERE catalog_item_id = ? AND model = ? AND model_version = ?
                """, catalogItemId, model, modelVersion);
    }

    @Override
    public Optional<String> findVectorLiteral(
            UUID catalogItemId, String model, String modelVersion) {
        List<String> rows = jdbc.query("""
                SELECT embedding::text
                FROM catalog_item_embeddings
                WHERE catalog_item_id = ? AND model = ? AND model_version = ?
                  AND status = 'READY'
                """, (rs, rowNum) -> rs.getString(1), catalogItemId, model, modelVersion);
        return rows.stream().findFirst();
    }

    @Override
    public List<StoredEmbedding> findAll(String model, String modelVersion, int limit) {
        return jdbc.query("""
                SELECT catalog_item_id, model, model_version, dimensions,
                       content_hash, status, failure_reason, created_at, updated_at
                FROM catalog_item_embeddings
                WHERE model = ? AND model_version = ?
                ORDER BY updated_at DESC, catalog_item_id
                LIMIT ?
                """, ROW_MAPPER, model, modelVersion, limit);
    }

    static String toVectorLiteral(float[] vector) {
        StringBuilder builder = new StringBuilder(vector.length * 12 + 2);
        builder.append('[');
        for (int index = 0; index < vector.length; index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(Float.toString(vector[index]));
        }
        builder.append(']');
        return builder.toString();
    }

    private static StoredEmbedding mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new StoredEmbedding(
                rs.getObject("catalog_item_id", UUID.class),
                rs.getString("model"),
                rs.getString("model_version"),
                rs.getInt("dimensions"),
                rs.getString("content_hash"),
                EmbeddingStatus.valueOf(rs.getString("status")),
                rs.getString("failure_reason"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return "Embedding generation failed";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}

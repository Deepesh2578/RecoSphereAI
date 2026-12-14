package com.recosherai.recommendation.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.recosherai.recommendation.domain.CandidateRow;

@Repository
public class JdbcRecommendationCandidateRepository
        implements RecommendationCandidateRepository {

    private static final String EMBEDDING_FILTER = """
            pe.model = ? AND pe.model_version = ? AND pe.status = 'READY'
              AND pe.dimensions = ? AND vector_dims(pe.embedding) = ?
            """;

    private final JdbcTemplate jdbc;

    public JdbcRecommendationCandidateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CandidateRow> findCandidates(CandidateQuery query) {
        if (query.limit() < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }

        List<Object> arguments = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                WITH eligible AS (
                    SELECT e.catalog_item_id AS id, e.embedding,
                           i.title, i.release_year, c.slug AS category_slug
                    FROM catalog_item_embeddings e
                    JOIN catalog_items i ON i.id = e.catalog_item_id
                    JOIN categories c ON c.id = i.category_id
                    WHERE e.model = ? AND e.model_version = ?
                      AND e.status = 'READY'
                      AND e.dimensions = ? AND vector_dims(e.embedding) = ?
                      AND i.active = ?
                """);
        arguments.add(query.model());
        arguments.add(query.modelVersion());
        arguments.add(query.dimensions());
        arguments.add(query.dimensions());
        arguments.add(query.activeOnly());

        if (query.resultCategorySlug() != null) {
            sql.append("  AND c.slug = ?\n");
            arguments.add(query.resultCategorySlug());
        }
        if (query.restrictToPreferredCategories()) {
            appendInClause(sql, "  AND c.slug IN (", query.preferredCategories(), arguments);
        }
        appendNotInClause(sql, "  AND e.catalog_item_id NOT IN (", query.excludeIds(), arguments);
        sql.append("""
                ),
                pos AS (
                    SELECT pe.catalog_item_id, pe.embedding
                    FROM catalog_item_embeddings pe
                    WHERE
                """);
        appendInClause(sql, "pe.catalog_item_id IN (", query.positiveIds(), arguments);
        addEmbeddingArguments(arguments, query);
        sql.append("      AND ").append(EMBEDDING_FILTER).append("""
                    ),
                neg AS (
                    SELECT pe.catalog_item_id, pe.embedding
                    FROM catalog_item_embeddings pe
                    WHERE
                """);
        appendInClause(sql, "pe.catalog_item_id IN (", query.negativeIds(), arguments);
        addEmbeddingArguments(arguments, query);
        sql.append("      AND ").append(EMBEDDING_FILTER).append("""
                    )
                SELECT *
                FROM (
                    SELECT el.id, el.title, el.category_slug, el.release_year,
                           bp.catalog_item_id AS best_positive_id,
                           bp.similarity AS positive_similarity,
                           bn.catalog_item_id AS best_negative_id,
                           bn.similarity AS negative_similarity,
                """);

        if (query.textVector() != null && query.textVector().length > 0) {
            sql.append("          1 - (el.embedding <=> CAST(? AS vector)) AS text_similarity\n");
            arguments.add(vectorLiteral(query.textVector()));
        } else {
            sql.append("          NULL::double precision AS text_similarity\n");
        }

        sql.append("""
                    FROM eligible el
                    LEFT JOIN LATERAL (
                        SELECT p.catalog_item_id,
                               1 - (el.embedding <=> p.embedding) AS similarity
                        FROM pos p
                        ORDER BY el.embedding <=> p.embedding
                        LIMIT 1
                    ) bp ON true
                    LEFT JOIN LATERAL (
                        SELECT n.catalog_item_id,
                               1 - (el.embedding <=> n.embedding) AS similarity
                        FROM neg n
                        ORDER BY el.embedding <=> n.embedding
                        LIMIT 1
                    ) bn ON true
                ) ranked
                ORDER BY GREATEST(
                             COALESCE(positive_similarity, 0),
                             COALESCE(text_similarity, 0)) DESC,
                         release_year DESC NULLS LAST,
                         title ASC,
                         id ASC
                LIMIT ?
                """);
        arguments.add(query.limit());

        return List.copyOf(jdbc.query(
                sql.toString(), this::mapCandidate, arguments.toArray()));
    }

    @Override
    public List<CandidateRow> findDiscoveryCandidates(
            String model,
            String modelVersion,
            int dimensions,
            boolean activeOnly,
            String categorySlug,
            int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }

        StringBuilder sql = new StringBuilder("""
                SELECT e.catalog_item_id AS id, i.title, i.release_year,
                       c.slug AS category_slug,
                       NULL::uuid AS best_positive_id,
                       NULL::double precision AS positive_similarity,
                       NULL::uuid AS best_negative_id,
                       NULL::double precision AS negative_similarity,
                       NULL::double precision AS text_similarity
                FROM catalog_item_embeddings e
                JOIN catalog_items i ON i.id = e.catalog_item_id
                JOIN categories c ON c.id = i.category_id
                WHERE e.model = ? AND e.model_version = ?
                  AND e.status = 'READY'
                  AND e.dimensions = ? AND vector_dims(e.embedding) = ?
                  AND i.active = ?
                """);
        List<Object> arguments = new ArrayList<>(List.of(
                model, modelVersion, dimensions, dimensions, activeOnly));

        if (categorySlug != null) {
            sql.append("  AND c.slug = ?\n");
            arguments.add(categorySlug);
        }

        sql.append("""
                ORDER BY c.slug ASC, i.release_year DESC NULLS LAST,
                         i.title ASC, i.id ASC
                LIMIT ?
                """);
        arguments.add(limit);

        return List.copyOf(jdbc.query(
                sql.toString(), this::mapCandidate, arguments.toArray()));
    }

    @Override
    public Optional<float[]> findVector(
            UUID catalogItemId, String model, String modelVersion, int dimensions) {
        List<String> rows = jdbc.query("""
                SELECT embedding::text
                FROM catalog_item_embeddings
                WHERE catalog_item_id = ?
                  AND model = ? AND model_version = ?
                  AND status = 'READY'
                  AND dimensions = ? AND vector_dims(embedding) = ?
                """,
                (rs, rowNum) -> rs.getString(1),
                catalogItemId, model, modelVersion, dimensions, dimensions);
        return rows.isEmpty() ? Optional.empty() : Optional.of(parseVector(rows.getFirst()));
    }

    @Override
    public Map<UUID, float[]> findVectors(
            Collection<UUID> catalogItemIds,
            String model,
            String modelVersion,
            int dimensions) {
        if (catalogItemIds == null || catalogItemIds.isEmpty()) {
            return Map.of();
        }

        List<Object> arguments = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT catalog_item_id, embedding::text
                FROM catalog_item_embeddings
                WHERE
                """);
        appendInClause(sql, "catalog_item_id IN (", catalogItemIds, arguments);
        sql.append("""
                  AND model = ? AND model_version = ?
                  AND status = 'READY'
                  AND dimensions = ? AND vector_dims(embedding) = ?
                """);
        arguments.add(model);
        arguments.add(modelVersion);
        arguments.add(dimensions);
        arguments.add(dimensions);

        Map<UUID, float[]> vectors = new LinkedHashMap<>();
        jdbc.query(sql.toString(), (ResultSet rs) -> {
            vectors.put(
                    rs.getObject("catalog_item_id", UUID.class),
                    parseVector(rs.getString(2)));
        }, arguments.toArray());
        return Map.copyOf(vectors);
    }

    private CandidateRow mapCandidate(ResultSet rs, int rowNum) throws SQLException {
        return new CandidateRow(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getString("category_slug"),
                (Integer) rs.getObject("release_year"),
                (Double) rs.getObject("positive_similarity"),
                (Double) rs.getObject("text_similarity"),
                (Double) rs.getObject("negative_similarity"),
                rs.getObject("best_positive_id", UUID.class),
                rs.getObject("best_negative_id", UUID.class));
    }

    private static void addEmbeddingArguments(
            List<Object> arguments, CandidateQuery query) {
        arguments.add(query.model());
        arguments.add(query.modelVersion());
        arguments.add(query.dimensions());
        arguments.add(query.dimensions());
    }

    private static void appendInClause(
            StringBuilder sql, String prefix, Collection<?> values, List<Object> arguments) {
        if (values == null || values.isEmpty()) {
            sql.append(prefix).append("NULL) -- empty preference list\n");
            return;
        }
        sql.append(prefix);
        int index = 0;
        for (Object value : values) {
            if (index > 0) {
                sql.append(", ");
            }
            sql.append('?');
            arguments.add(value);
            index++;
        }
        sql.append(")\n");
    }

    private static void appendNotInClause(
            StringBuilder sql, String prefix, Collection<?> values, List<Object> arguments) {
        if (values == null || values.isEmpty()) {
            return;
        }
        appendInClause(sql, prefix, values, arguments);
    }

    static String vectorLiteral(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("Vector must not be empty");
        }
        StringBuilder builder = new StringBuilder(vector.length * 12 + 2);
        builder.append('[');
        for (int index = 0; index < vector.length; index++) {
            if (!Float.isFinite(vector[index])) {
                throw new IllegalArgumentException("Vector contains a non-finite value");
            }
            if (index > 0) {
                builder.append(',');
            }
            builder.append(Float.toString(vector[index]));
        }
        builder.append(']');
        return builder.toString();
    }

    static float[] parseVector(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Stored vector is empty");
        }
        String body = value.trim();
        if (body.startsWith("[")) {
            body = body.substring(1);
        }
        if (body.endsWith("]")) {
            body = body.substring(0, body.length() - 1);
        }
        if (body.isBlank()) {
            return new float[0];
        }

        String[] parts = body.split(",");
        float[] vector = new float[parts.length];
        for (int index = 0; index < parts.length; index++) {
            vector[index] = Float.parseFloat(parts[index].trim());
        }
        return vector;
    }
}

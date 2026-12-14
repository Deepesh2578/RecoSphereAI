package com.recosherai.search.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.recosherai.search.domain.SearchCandidate;

/**
 * Exact pgvector cosine search.
 *
 * <p>Every compatibility condition is enforced in SQL:</p>
 * <ul>
 *   <li>stored model and model version must equal the query model identity</li>
 *   <li>status must be {@code READY}</li>
 *   <li>declared and actual vector dimensions must equal the query dimensions</li>
 *   <li>the catalog item must be active unless the caller explicitly asks
 *       for inactive items</li>
 * </ul>
 *
 * <p>Cosine distance {@code <=>} is used consistently for ordering; the API
 * exposes {@code 1 - distance} as cosine similarity. No approximate index is
 * used, so the ranking is exact for the eligible candidate set.</p>
 */
@Repository
public class JdbcSemanticSearchRepository implements SemanticSearchRepository {

    private final JdbcTemplate jdbc;

    public JdbcSemanticSearchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<SearchCandidate> search(
            float[] queryVector,
            String model,
            String modelVersion,
            int dimensions,
            boolean active,
            String categorySlug,
            int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }

        StringBuilder sql = new StringBuilder("""
                WITH query_vector AS (SELECT CAST(? AS vector) AS v)
                SELECT e.catalog_item_id AS id,
                       1 - (e.embedding <=> qv.v) AS similarity
                FROM catalog_item_embeddings e
                JOIN catalog_items i ON i.id = e.catalog_item_id
                JOIN categories c ON c.id = i.category_id
                CROSS JOIN query_vector qv
                WHERE e.model = ?
                  AND e.model_version = ?
                  AND e.status = 'READY'
                  AND e.dimensions = ?
                  AND vector_dims(e.embedding) = ?
                  AND i.active = ?
                """);

        List<Object> arguments = new ArrayList<>();
        arguments.add(vectorLiteral(queryVector));
        arguments.add(model);
        arguments.add(modelVersion);
        arguments.add(dimensions);
        arguments.add(dimensions);
        arguments.add(active);

        if (categorySlug != null && !categorySlug.isBlank()) {
            sql.append("  AND c.slug = ?\n");
            arguments.add(categorySlug);
        }

        sql.append("""
                ORDER BY e.embedding <=> qv.v, e.catalog_item_id ASC
                LIMIT ?
                """);
        arguments.add(limit);

        List<SearchCandidate> candidates = jdbc.query(
                sql.toString(),
                (rs, rowNum) -> new SearchCandidate(
                        rs.getObject("id", UUID.class),
                        rowNum + 1,
                        rs.getDouble("similarity")),
                arguments.toArray());

        return List.copyOf(candidates);
    }

    static String vectorLiteral(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("Query vector must not be empty");
        }

        StringBuilder builder = new StringBuilder(vector.length * 12 + 2);
        builder.append('[');
        for (int index = 0; index < vector.length; index++) {
            if (!Float.isFinite(vector[index])) {
                throw new IllegalArgumentException("Query vector contains a non-finite value");
            }
            if (index > 0) {
                builder.append(',');
            }
            builder.append(Float.toString(vector[index]));
        }
        builder.append(']');
        return builder.toString();
    }
}

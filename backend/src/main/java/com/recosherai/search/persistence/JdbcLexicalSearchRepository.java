package com.recosherai.search.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.recosherai.search.domain.SearchCandidate;

/**
 * PostgreSQL full-text search using {@code websearch_to_tsquery}.
 *
 * <p>The stored generated vector already covers title (weight A) and
 * description (weight B). Category name (weight C) and tags (weight D) live in
 * related tables, so they are appended at query time. This keeps a single
 * source of truth for catalog data instead of duplicating category/tag text
 * into {@code catalog_items}.</p>
 *
 * <p>No user input is concatenated into SQL. The query text is passed as a
 * bind parameter to {@code websearch_to_tsquery}, which also makes malformed
 * search syntax safe and predictable.</p>
 */
@Repository
public class JdbcLexicalSearchRepository implements LexicalSearchRepository {

    private final JdbcTemplate jdbc;

    public JdbcLexicalSearchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<SearchCandidate> search(
            String query,
            boolean active,
            String categorySlug,
            int limit) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Lexical query must not be blank");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }

        StringBuilder sql = new StringBuilder("""
                WITH query AS (SELECT websearch_to_tsquery('english', ?) AS tsq),
                documents AS (
                    SELECT i.id,
                           i.search_vector
                               || setweight(to_tsvector('english', coalesce(c.name, '')), 'C')
                               || setweight(to_tsvector('english', coalesce(tg.tags, '')), 'D')
                               AS document
                    FROM catalog_items i
                    JOIN categories c ON c.id = i.category_id
                    LEFT JOIN LATERAL (
                        SELECT string_agg(t.tag, ' ') AS tags
                        FROM catalog_item_tags t
                        WHERE t.catalog_item_id = i.id
                    ) tg ON true
                    WHERE i.active = ?
                """);

        List<Object> arguments = new ArrayList<>();
        arguments.add(query);
        arguments.add(active);

        if (categorySlug != null && !categorySlug.isBlank()) {
            sql.append("      AND c.slug = ?\n");
            arguments.add(categorySlug);
        }

        sql.append("""
                )
                SELECT d.id, ts_rank_cd(d.document, q.tsq) AS rank
                FROM documents d
                CROSS JOIN query q
                WHERE d.document @@ q.tsq
                ORDER BY rank DESC, d.id ASC
                LIMIT ?
                """);
        arguments.add(limit);

        List<SearchCandidate> candidates = jdbc.query(
                sql.toString(),
                (rs, rowNum) -> new SearchCandidate(
                        rs.getObject("id", UUID.class),
                        rowNum + 1,
                        rs.getDouble("rank")),
                arguments.toArray());

        return List.copyOf(candidates);
    }
}

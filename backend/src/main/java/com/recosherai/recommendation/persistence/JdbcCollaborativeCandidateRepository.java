package com.recosherai.recommendation.persistence;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.recosherai.identity.persistence.PositiveSeed;

/**
 * Item-item cosine baseline computed on demand from explicit feedback.
 *
 * <p>Positive weights are LIKE=1.0 and saved-only=saveWeight. DISLIKE is never
 * included. Each user's contribution is damped by {@code 1/sqrt(1+n_u)} so a
 * highly active user cannot dominate. Item-item similarity is the cosine of
 * the damped positive vectors:</p>
 *
 * <pre>
 * sim(i,j) = Σ_v x(v,i)·x(v,j) / (||x(·,i)|| · ||x(·,j)||)
 * </pre>
 *
 * <p>Support counts distinct <em>other</em> users who have positive feedback on
 * both the seed and the candidate. The requesting user is excluded, so their
 * own feedback can never create collaborative evidence for themselves.</p>
 *
 * <p>The query is bounded by seed count, candidate limit, support threshold,
 * and a statement timeout. It returns aggregate scores only. Seed users are
 * resolved item-first so the {@code (catalog_item_id, user_id)} index bounds the
 * co-occurrence self-join to a neighborhood instead of the whole feedback set.</p>
 */
@Repository
public class JdbcCollaborativeCandidateRepository
        implements CollaborativeCandidateRepository {

    private final JdbcTemplate jdbc;

    public JdbcCollaborativeCandidateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<CollaborativeCandidateRow> findCandidates(
            UUID userId,
            List<PositiveSeed> seeds,
            Collection<UUID> excludedIds,
            double saveWeight,
            int minSupport,
            int limit,
            int timeoutSeconds) {
        if (seeds == null || seeds.isEmpty()) {
            return List.of();
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        if (minSupport < 2) {
            throw new IllegalArgumentException(
                    "minSupport must be at least 2 for privacy");
        }
        if (saveWeight < 0.0 || saveWeight > 1.0) {
            throw new IllegalArgumentException(
                    "saveWeight must be between 0 and 1");
        }

        List<Object> arguments = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                WITH seed(item_id, seed_weight) AS (
                    VALUES
                """);

        for (int index = 0; index < seeds.size(); index++) {
            if (index > 0) {
                sql.append(",\n");
            }
            sql.append("        (?::uuid, ?::double precision)");
        }
        for (PositiveSeed seed : seeds) {
            arguments.add(seed.itemId());
            arguments.add(seedWeight(seed, saveWeight));
        }

        sql.append("""
                ),
                seed_users AS (
                    SELECT DISTINCT f.user_id
                    FROM seed s
                    JOIN user_item_feedback f
                      ON f.catalog_item_id = s.item_id
                    WHERE (f.sentiment = 'LIKE' OR f.saved = true)
                      AND f.user_id <> ?
                ),
                positive_rows AS (
                    SELECT f.user_id,
                           f.catalog_item_id,
                           CASE WHEN f.sentiment = 'LIKE'
                               THEN 1.0::double precision
                               ELSE ?::double precision
                           END AS base_weight,
                           (count(*) OVER (PARTITION BY f.user_id))
                               ::double precision AS user_positive_count
                    FROM user_item_feedback f
                    WHERE f.sentiment = 'LIKE' OR f.saved = true
                ),
                x AS (
                    SELECT user_id,
                           catalog_item_id,
                           base_weight / sqrt(1.0 + user_positive_count) AS weight
                    FROM positive_rows
                ),
                neighbors AS (
                    SELECT x.user_id,
                           x.catalog_item_id,
                           x.weight
                    FROM x
                    JOIN seed_users su ON su.user_id = x.user_id
                ),
                item_norm AS (
                    SELECT catalog_item_id, sqrt(sum(weight * weight)) AS norm
                    FROM x
                    GROUP BY catalog_item_id
                ),
                pairs AS (
                    SELECT x2.catalog_item_id AS candidate_id,
                           s.item_id AS seed_id,
                           s.seed_weight,
                           count(DISTINCT x1.user_id) AS support,
                           sum(x1.weight * x2.weight) AS dot
                    FROM seed s
                    JOIN neighbors x1 ON x1.catalog_item_id = s.item_id
                    JOIN neighbors x2 ON x2.user_id = x1.user_id
                    WHERE x1.user_id <> ?
                      AND x2.catalog_item_id <> s.item_id
                """);
        arguments.add(userId);
        arguments.add(saveWeight);
        arguments.add(userId);

        appendExclusions(sql, excludedIds, arguments);
        sql.append("""
                    GROUP BY x2.catalog_item_id, s.item_id, s.seed_weight
                    HAVING count(DISTINCT x1.user_id) >= ?
                )
                SELECT p.candidate_id,
                       max(p.support) AS support,
                       sum(p.seed_weight
                               * (p.dot / (ns.norm * nc.norm)))
                           / sum(p.seed_weight) AS cf_raw
                FROM pairs p
                JOIN item_norm ns ON ns.catalog_item_id = p.seed_id
                JOIN item_norm nc ON nc.catalog_item_id = p.candidate_id
                JOIN catalog_items i
                  ON i.id = p.candidate_id AND i.active = true
                GROUP BY p.candidate_id
                ORDER BY cf_raw DESC, support DESC, p.candidate_id ASC
                LIMIT ?
                """);
        arguments.add(minSupport);
        arguments.add(limit);

        String finalSql = sql.toString();
        return jdbc.query(connection -> {
            PreparedStatement statement = connection.prepareStatement(finalSql);
            for (int index = 0; index < arguments.size(); index++) {
                statement.setObject(index + 1, arguments.get(index));
            }
            if (timeoutSeconds > 0) {
                statement.setQueryTimeout(timeoutSeconds);
            }
            return statement;
        }, (resultSet, rowNumber) -> new CollaborativeCandidateRow(
                resultSet.getObject("candidate_id", UUID.class),
                resultSet.getDouble("cf_raw"),
                resultSet.getInt("support")));
    }

    /**
     * A LIKE is always 1.0. A saved-only item uses the configured weight. If
     * both flags are present, the LIKE weight wins and is never summed.
     */
    private static double seedWeight(PositiveSeed seed, double saveWeight) {
        return seed.liked() ? 1.0 : Math.max(0.0, saveWeight);
    }

    private static void appendExclusions(
            StringBuilder sql, Collection<UUID> excludedIds, List<Object> arguments) {
        if (excludedIds == null || excludedIds.isEmpty()) {
            return;
        }
        sql.append("      AND x2.catalog_item_id NOT IN (");
        int index = 0;
        for (UUID excluded : excludedIds) {
            if (index > 0) {
                sql.append(", ");
            }
            sql.append('?');
            arguments.add(excluded);
            index++;
        }
        sql.append(")\n");
    }
}

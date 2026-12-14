package com.recosherai.evaluation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.repository.CategoryRepository;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.identity.persistence.FeedbackRepository;
import com.recosherai.identity.persistence.PositiveSeed;
import com.recosherai.recommendation.api.RecommendationApplied;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.config.CollaborativeProperties;
import com.recosherai.recommendation.config.HybridProperties;
import com.recosherai.recommendation.config.RecommendationProperties;
import com.recosherai.recommendation.domain.CollaborativeCandidate;
import com.recosherai.recommendation.domain.ItemItemCollaborativeScorer;
import com.recosherai.recommendation.persistence.JdbcCollaborativeCandidateRepository;
import com.recosherai.recommendation.persistence.JdbcRecommendationCandidateRepository;
import com.recosherai.recommendation.service.HybridRecommendationService;
import com.recosherai.recommendation.service.RecommendationService;

/**
 * Seeds a synthetic dataset into a real PostgreSQL/pgvector schema and runs all
 * four strategies through the real services. Held-out interactions are never
 * inserted, so similarity, candidate generation, and scoring cannot see them.
 */
public final class EvaluationHarness {

    public static final List<String> STRATEGIES =
            List.of("discovery", "content", "collaborative", "hybrid");

    private final JdbcTemplate jdbc;
    private final RecommendationService content;
    private final HybridRecommendationService hybrid;
    private final JdbcCollaborativeCandidateRepository collaborative;
    private final FeedbackRepository feedback;
    private final CollaborativeProperties collaborativeProperties;
    private final EmbeddingProperties embeddingProperties;
    private final CatalogItemRepository catalogItems;
    private final CategoryRepository categories;
    private final EmbeddingProvider provider;

    public EvaluationHarness(
            JdbcTemplate jdbc,
            CatalogItemRepository catalogItems,
            CategoryRepository categories,
            EmbeddingProvider provider,
            EmbeddingProperties embeddingProperties,
            RecommendationProperties recommendationProperties,
            CollaborativeProperties collaborativeProperties,
            HybridProperties hybridProperties) {
        this.jdbc = jdbc;
        this.feedback = new FeedbackRepository(jdbc);
        JdbcRecommendationCandidateRepository candidateRepository =
                new JdbcRecommendationCandidateRepository(jdbc);
        this.collaborative = new JdbcCollaborativeCandidateRepository(jdbc);
        this.content = new RecommendationService(
                candidateRepository,
                catalogItems,
                categories,
                provider,
                embeddingProperties,
                recommendationProperties);
        this.hybrid = new HybridRecommendationService(
                content,
                collaborative,
                candidateRepository,
                catalogItems,
                feedback,
                recommendationProperties,
                collaborativeProperties,
                hybridProperties,
                embeddingProperties);
        this.collaborativeProperties = collaborativeProperties;
        this.embeddingProperties = embeddingProperties;
        this.catalogItems = catalogItems;
        this.categories = categories;
        this.provider = provider;
    }

    /** A new harness over the same database with different tuning properties. */
    public EvaluationHarness with(
            RecommendationProperties recommendation,
            CollaborativeProperties collaborative,
            HybridProperties hybrid) {
        return new EvaluationHarness(
                jdbc,
                catalogItems,
                categories,
                provider,
                embeddingProperties,
                recommendation,
                collaborative,
                hybrid);
    }

    public Map<UUID, StrategyOutput> runHybrid(
            SyntheticDataset dataset,
            List<SyntheticUser> users,
            int k,
            boolean diversity) {
        Map<UUID, StrategyOutput> outputs = new LinkedHashMap<>();
        for (SyntheticUser user : users) {
            List<UUID> likes = user.trainLikes().stream().limit(10).toList();
            List<UUID> dislikes = user.trainDislikes().stream().limit(10).toList();
            List<UUID> engaged = new ArrayList<>(user.trainLikes());
            engaged.addAll(user.trainDislikes());
            List<PositiveSeed> seeds = likes.stream()
                    .map(item -> new PositiveSeed(item, true, false))
                    .toList();
            RecommendationRequest request = new RecommendationRequest(
                    likes,
                    dislikes,
                    preferredCategories(dataset, user),
                    null,
                    null,
                    k,
                    diversity);
            RecommendationResponse response = hybrid.recommend(
                    user.id(), request, seeds, engaged);
            outputs.put(user.id(), new StrategyOutput(
                    ids(response),
                    response.collaborative().applied(),
                    response.collaborative().reason()));
        }
        return outputs;
    }

    public RecommendationService contentService() {
        return content;
    }

    public HybridRecommendationService hybridService() {
        return hybrid;
    }

    public JdbcCollaborativeCandidateRepository collaborativeRepository() {
        return collaborative;
    }

    public void resetDatabase() {        jdbc.update("DELETE FROM user_preferences");
        jdbc.update("DELETE FROM user_item_feedback");
        jdbc.update("DELETE FROM catalog_item_embeddings");
        jdbc.update("DELETE FROM catalog_items");
        jdbc.update("DELETE FROM users");
        jdbc.update("DELETE FROM categories");
    }

    public void seed(SyntheticDataset dataset) {
        Map<String, UUID> categoryIds = new LinkedHashMap<>();
        List<Object[]> categoryRows = new ArrayList<>();
        for (SyntheticCategory category : dataset.categories()) {
            categoryIds.put(category.slug(), category.id());
            categoryRows.add(new Object[] {
                    category.id(), category.slug(), category.name(), null});
        }
        jdbc.batchUpdate("""
                INSERT INTO categories (id, slug, name, description)
                VALUES (?, ?, ?, ?)
                """, categoryRows);

        List<Object[]> itemRows = new ArrayList<>();
        List<Object[]> embeddingRows = new ArrayList<>();
        for (int index = 0; index < dataset.items().size(); index++) {
            SyntheticItem item = dataset.items().get(index);
            itemRows.add(new Object[] {
                    item.id(),
                    item.title(),
                    item.title() + " description",
                    categoryIds.get(item.categorySlug()),
                    2000 + Math.floorMod(item.id().hashCode(), 25),
                    item.active()});
            embeddingRows.add(new Object[] {
                    item.id(),
                    embeddingProperties.model(),
                    embeddingProperties.modelVersion(),
                    embeddingProperties.dimensions(),
                    "e".repeat(64),
                    literal(item.embedding())});
        }
        jdbc.batchUpdate("""
                INSERT INTO catalog_items
                    (id, title, description, category_id, release_year, active)
                VALUES (?, ?, ?, ?, ?, ?)
                """, itemRows);
        jdbc.batchUpdate("""
                INSERT INTO catalog_item_embeddings
                    (catalog_item_id, model, model_version, dimensions,
                     content_hash, embedding, status, failure_reason)
                VALUES (?, ?, ?, ?, ?, CAST(? AS vector), 'READY', NULL)
                """, embeddingRows);

        List<Object[]> userRows = new ArrayList<>();
        for (SyntheticUser user : dataset.users()) {
            userRows.add(new Object[] {
                    user.id(),
                    user.username(),
                    "$2a$12$abcdefghijklmnopqrstuv",
                    "USER",
                    true});
        }
        jdbc.batchUpdate("""
                INSERT INTO users (id, username, password_hash, role, enabled)
                VALUES (?, ?, ?, ?, ?)
                """, userRows);

        List<Object[]> feedbackRows = new ArrayList<>();
        for (SyntheticFeedback row : dataset.train()) {
            feedbackRows.add(new Object[] {
                    row.userId(), row.itemId(), row.sentiment(), false});
        }
        jdbc.batchUpdate("""
                INSERT INTO user_item_feedback
                    (user_id, catalog_item_id, sentiment, saved)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id, catalog_item_id) DO UPDATE
                    SET sentiment = EXCLUDED.sentiment, saved = false
                """, feedbackRows);
    }

    public Map<String, StrategyResult> runAll(
            SyntheticDataset dataset, int k, boolean diversity) {
        Map<String, Map<UUID, StrategyOutput>> outputs = run(dataset, k, diversity);
        Map<String, StrategyResult> results = new LinkedHashMap<>();
        for (String strategy : STRATEGIES) {
            results.put(strategy, summarize(
                    dataset, strategy, outputs.get(strategy), k));
        }
        return results;
    }

    public Map<String, Map<UUID, StrategyOutput>> run(
            SyntheticDataset dataset, int k, boolean diversity) {
        Map<String, Map<UUID, StrategyOutput>> outputs = new LinkedHashMap<>();
        for (String strategy : STRATEGIES) {
            outputs.put(strategy, new LinkedHashMap<>());
        }
        for (SyntheticUser user : dataset.users()) {
            List<UUID> likes = user.trainLikes().stream().limit(10).toList();
            List<UUID> dislikes = user.trainDislikes().stream().limit(10).toList();
            List<UUID> engaged = new ArrayList<>(user.trainLikes());
            engaged.addAll(user.trainDislikes());
            List<PositiveSeed> seeds = likes.stream()
                    .map(item -> new PositiveSeed(item, true, false))
                    .toList();
            RecommendationRequest request = new RecommendationRequest(
                    likes,
                    dislikes,
                    preferredCategories(dataset, user),
                    null,
                    null,
                    k,
                    diversity);

            RecommendationResponse discovery = content.discovery(
                    null, k, diversity, false,
                    new RecommendationApplied(null, List.of(), List.of(), List.of(),
                            null, null, diversity, 0));
            outputs.get("discovery").put(user.id(), new StrategyOutput(
                    ids(discovery), false, "not_evaluated"));

            RecommendationResponse contentResponse = content.recommend(request, engaged);
            outputs.get("content").put(user.id(), new StrategyOutput(
                    ids(contentResponse), false, "not_evaluated"));

            outputs.get("collaborative").put(user.id(),
                    runCollaborative(user.id(), seeds, engaged, k));

            RecommendationResponse hybridResponse = hybrid.recommend(
                    user.id(), request, seeds, engaged);
            outputs.get("hybrid").put(user.id(), new StrategyOutput(
                    ids(hybridResponse),
                    hybridResponse.collaborative().applied(),
                    hybridResponse.collaborative().reason()));
        }
        return outputs;
    }

    public StrategyResult summarize(
            SyntheticDataset dataset,
            String strategy,
            Map<UUID, StrategyOutput> outputs,
            int k) {
        Map<UUID, float[]> vectors = dataset.vectors();
        List<Double> precision = new ArrayList<>();
        List<Double> recall = new ArrayList<>();
        List<Double> ndcg = new ArrayList<>();
        List<Double> reciprocal = new ArrayList<>();
        List<Double> diversity = new ArrayList<>();
        List<Double> coldUserRecall = new ArrayList<>();
        List<Double> coldItemRecall = new ArrayList<>();
        Set<UUID> coldHoldout = new LinkedHashSet<>();
        Set<UUID> recommended = new LinkedHashSet<>();
        Map<UUID, Integer> frequency = new LinkedHashMap<>();
        dataset.items().forEach(item -> frequency.put(item.id(), 0));

        Map<String, double[]> segments = new LinkedHashMap<>();
        int userCoverage = 0;
        int usersWithHoldout = 0;
        int coldUsersWithHoldout = 0;
        int applied = 0;
        int returnedTotal = 0;

        for (SyntheticUser user : dataset.users()) {
            StrategyOutput output = outputs.get(user.id());
            List<UUID> ranked = output == null ? List.of() : output.ids();
            Set<UUID> relevant = dataset.holdoutFor(user.id());

            recommended.addAll(ranked);
            ranked.forEach(id -> frequency.merge(id, 1, Integer::sum));
            returnedTotal += ranked.size();
            if (!ranked.isEmpty()) {
                userCoverage++;
            }
            if (output != null && output.collaborativeApplied()) {
                applied++;
            }
            if (ranked.size() >= 2) {
                diversity.add(EvaluationMetrics.intraListDiversity(ranked, vectors));
            }
            if (!relevant.isEmpty()) {
                usersWithHoldout++;
                precision.add(EvaluationMetrics.precisionAtK(ranked, relevant, k));
                recall.add(EvaluationMetrics.recallAtK(ranked, relevant, k));
                ndcg.add(EvaluationMetrics.ndcgAtK(ranked, relevant, k));
                reciprocal.add(EvaluationMetrics.reciprocalRank(ranked, relevant, k));

                String segment = densitySegment(user.trainPositiveCount());
                double[] values = segments.computeIfAbsent(
                        segment, key -> new double[3]);
                values[0]++;
                values[1] += EvaluationMetrics.precisionAtK(ranked, relevant, k);
                values[2] += EvaluationMetrics.recallAtK(ranked, relevant, k);
            }
            if (dataset.coldUsers().contains(user.id()) && !relevant.isEmpty()) {
                coldUsersWithHoldout++;
                coldUserRecall.add(EvaluationMetrics.recallAtK(ranked, relevant, k));
            }
            Set<UUID> coldRelevant = new LinkedHashSet<>(relevant);
            coldRelevant.retainAll(dataset.coldItems());
            if (!coldRelevant.isEmpty()) {
                coldHoldout.addAll(coldRelevant);
                coldItemRecall.add(EvaluationMetrics.recallAtK(ranked, coldRelevant, k));
            }
        }

        List<Double> frequencies = frequency.values().stream()
                .map(Integer::doubleValue)
                .toList();
        Map<String, StrategyResult.SegmentResult> segmentResults = new LinkedHashMap<>();
        for (String label : List.of("0-1", "2-4", "5-9", "10+")) {
            double[] values = segments.get(label);
            if (values != null && values[0] > 0) {
                segmentResults.put(label, new StrategyResult.SegmentResult(
                        label,
                        (int) values[0],
                        values[1] / values[0],
                        values[2] / values[0]));
            }
        }

        return new StrategyResult(
                dataset.spec().name(),
                strategy,
                dataset.users().size(),
                usersWithHoldout,
                mean(precision),
                mean(recall),
                mean(ndcg),
                mean(reciprocal),
                dataset.items().isEmpty() ? 0.0 : recommended.size() / (double) dataset.items().size(),
                userCoverage / (double) dataset.users().size(),
                coldUsersWithHoldout,
                mean(coldUserRecall),
                coldHoldout.size(),
                mean(coldItemRecall),
                mean(diversity),
                EvaluationMetrics.gini(frequencies),
                EvaluationMetrics.topShare(frequencies, 0.10),
                returnedTotal / (double) dataset.users().size(),
                applied / (double) dataset.users().size(),
                Map.copyOf(segmentResults));
    }

    public StrategyOutput runCollaborative(
            UUID userId,
            List<PositiveSeed> seeds,
            Collection<UUID> engaged,
            int k) {
        if (seeds.size() < collaborativeProperties.minSeeds()) {
            return new StrategyOutput(List.of(), false, "insufficient_seeds");
        }
        List<com.recosherai.recommendation.persistence.CollaborativeCandidateRow> rows =
                collaborative.findCandidates(
                        userId,
                        seeds,
                        engaged,
                        collaborativeProperties.saveWeight(),
                        collaborativeProperties.minSupport(),
                        collaborativeProperties.candidateLimit(),
                        collaborativeProperties.queryTimeoutSeconds());
        List<CollaborativeCandidate> ranked = rows.stream()
                .map(row -> new CollaborativeCandidate(
                        row.id(),
                        row.rawScore(),
                        ItemItemCollaborativeScorer.normalize(
                                row.rawScore(), row.support(), collaborativeProperties),
                        row.support()))
                .filter(candidate -> candidate.score() > 0.0)
                .sorted(Comparator
                        .comparingDouble(CollaborativeCandidate::score)
                        .reversed()
                        .thenComparing(CollaborativeCandidate::support,
                                Comparator.reverseOrder())
                        .thenComparing(CollaborativeCandidate::id))
                .toList();
        List<UUID> ids = ranked.stream()
                .limit(k)
                .map(CollaborativeCandidate::id)
                .toList();
        return new StrategyOutput(ids, !ids.isEmpty(), null);
    }

    private List<String> preferredCategories(
            SyntheticDataset dataset, SyntheticUser user) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<UUID, String> slugs = new LinkedHashMap<>();
        dataset.items().forEach(item -> slugs.put(item.id(), item.categorySlug()));
        for (UUID item : user.trainLikes()) {
            String slug = slugs.get(item);
            if (slug != null) {
                counts.merge(slug, 1, Integer::sum);
            }
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(2)
                .map(Map.Entry::getKey)
                .toList();
    }

    private static List<UUID> ids(RecommendationResponse response) {
        return response.content().stream()
                .map(item -> item.item().id())
                .toList();
    }

    private static String densitySegment(int positives) {
        if (positives <= 1) {
            return "0-1";
        }
        if (positives <= 4) {
            return "2-4";
        }
        if (positives <= 9) {
            return "5-9";
        }
        return "10+";
    }

    private static double mean(List<Double> values) {
        return values.isEmpty()
                ? 0.0
                : values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
    }

    private static String literal(float[] vector) {
        StringBuilder builder = new StringBuilder("[");
        for (int index = 0; index < vector.length; index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(vector[index]);
        }
        return builder.append(']').toString();
    }

    public record StrategyOutput(
            List<UUID> ids, boolean collaborativeApplied, String reason) {
    }
}

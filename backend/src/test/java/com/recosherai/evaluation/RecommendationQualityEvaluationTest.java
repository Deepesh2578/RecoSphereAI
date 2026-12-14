package com.recosherai.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.identity.persistence.PositiveSeed;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class RecommendationQualityEvaluationTest extends AbstractEvaluationIntegrationTest {

    private static final int K = 5;

    @Test
    void evaluatesFiveLeakageFreeDatasetsAcrossFourStrategies() {
        EvaluationHarness harness = harness();
        List<String> rows = new ArrayList<>();
        List<String> segmentRows = new ArrayList<>();
        String header = null;
        String segmentHeader = "dataset,strategy,segment,users,P@K,R@K";

        for (DatasetSpec spec : DatasetSpec.all()) {
            SyntheticDataset dataset = SyntheticDatasetGenerator.generate(spec);
            harness.resetDatabase();
            harness.seed(dataset);
            assertNoLeakage(dataset);

            Map<String, Map<UUID, EvaluationHarness.StrategyOutput>> first =
                    harness.run(dataset, K, true);
            Map<String, Map<UUID, EvaluationHarness.StrategyOutput>> second =
                    harness.run(dataset, K, true);

            for (String strategy : EvaluationHarness.STRATEGIES) {
                assertDeterministic(first.get(strategy), second.get(strategy), spec, strategy);
                StrategyResult result = harness.summarize(
                        dataset, strategy, first.get(strategy), K);
                assertValid(result, dataset);
                System.out.println("[phase9-eval] " + result.logLine(K));
                rows.add(result.csvRow());
                if (header == null) {
                    header = result.csvHeader();
                }
                for (String label : List.of("0-1", "2-4", "5-9", "10+")) {
                    StrategyResult.SegmentResult segment =
                            result.densitySegments().get(label);
                    if (segment == null) {
                        continue;
                    }
                    System.out.printf(java.util.Locale.ROOT,
                            "[phase9-eval-segment] dataset=%s strategy=%s "
                                    + "segment=%s users=%d P@%d=%.4f R@%d=%.4f%n",
                            spec.name(), strategy, segment.label(), segment.users(),
                            K, segment.precisionAtK(), K, segment.recallAtK());
                    segmentRows.add(String.join(",",
                            spec.name(),
                            strategy,
                            segment.label(),
                            Integer.toString(segment.users()),
                            String.format(java.util.Locale.ROOT, "%.4f",
                                    segment.precisionAtK()),
                            String.format(java.util.Locale.ROOT, "%.4f",
                                    segment.recallAtK())));
                }
            }
        }

        EvaluationArtifacts.write("quality-metrics.csv", header, rows);
        EvaluationArtifacts.write(
                "density-segments.csv", segmentHeader, segmentRows);
    }

    @Test
    void safeguardsCoverDuplicatesInactiveItemsNegativeEvidenceAndStarvation() {
        EvaluationHarness harness = harness();
        SyntheticDataset dataset =
                SyntheticDatasetGenerator.generate(DatasetSpec.smallDense());
        harness.resetDatabase();
        harness.seed(dataset);

        UUID seedItem = dataset.users().getFirst().trainLikes().getFirst();
        String categorySlug = jdbc.queryForObject("""
                SELECT c.slug FROM catalog_items i
                JOIN categories c ON c.id = i.category_id
                WHERE i.id = ?
                """, String.class, seedItem);
        UUID categoryId = jdbc.queryForObject(
                "SELECT id FROM categories WHERE slug = ?", UUID.class, categorySlug);
        UUID inactive = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO catalog_items (id, title, description, category_id, release_year, active)
                VALUES (?, 'Inactive Sentinel', 'inactive', ?, 2024, false)
                """, inactive, categoryId);
        jdbc.update("""
                INSERT INTO catalog_item_embeddings
                    (catalog_item_id, model, model_version, dimensions, content_hash,
                     embedding, status, failure_reason)
                SELECT ?, model, model_version, dimensions, content_hash,
                       embedding, status, failure_reason
                FROM catalog_item_embeddings WHERE catalog_item_id = ?
                """, inactive, seedItem);

        Map<String, Map<UUID, EvaluationHarness.StrategyOutput>> outputs =
                harness.run(dataset, K, true);
        for (Map.Entry<String, Map<UUID, EvaluationHarness.StrategyOutput>> entry
                : outputs.entrySet()) {
            for (EvaluationHarness.StrategyOutput output : entry.getValue().values()) {
                assertThat(output.ids())
                        .as("%s must not return an inactive item", entry.getKey())
                        .doesNotContain(inactive);
            }
        }

        // Negative suppression is checked directly against returned signals.
        for (SyntheticUser user : dataset.users()) {
            if (user.trainDislikes().isEmpty()) {
                continue;
            }
            RecommendationResponse response = harness.contentService().recommend(
                    new RecommendationRequest(
                            user.trainLikes().stream().limit(10).toList(),
                            user.trainDislikes().stream().limit(10).toList(),
                            List.of(), null, null, K, true),
                    java.util.stream.Stream.concat(
                            user.trainLikes().stream(),
                            user.trainDislikes().stream()).toList());
            response.content().forEach(item -> {
                Double negative = item.signals().negativeSimilarity();
                assertThat(negative == null
                        || negative < recommendationProperties.negativeSuppressionThreshold())
                        .as("suppressed item returned for %s", user.username())
                        .isTrue();
            });
        }

        // Candidate starvation: replace feedback with two disjoint groups.
        jdbc.update("DELETE FROM user_item_feedback");
        List<SyntheticUser> users = dataset.users();
        List<SyntheticItem> items = dataset.items();
        like(users.get(0).id(), items.get(0).id());
        like(users.get(0).id(), items.get(1).id());
        like(users.get(1).id(), items.get(2).id());
        like(users.get(1).id(), items.get(3).id());
        like(users.get(2).id(), items.get(4).id());
        like(users.get(2).id(), items.get(5).id());

        RecommendationRequest request = new RecommendationRequest(
                List.of(items.get(0).id(), items.get(1).id()),
                List.of(), List.of(), null, null, K, false);
        RecommendationResponse starved = harness.hybridService().recommend(
                users.get(0).id(),
                request,
                List.of(new PositiveSeed(items.get(0).id(), true, false),
                        new PositiveSeed(items.get(1).id(), true, false)),
                List.of(items.get(0).id(), items.get(1).id()));
        assertThat(starved.collaborative().reason()).isEqualTo("no_supported_neighbors");
        assertThat(starved.collaborative().applied()).isFalse();
        assertThat(starved.content())
                .allSatisfy(item -> assertThat(item.signals().collaborativeApplied()).isFalse());

        RecommendationResponse insufficient = harness.hybridService().recommend(
                users.get(0).id(),
                new RecommendationRequest(
                        List.of(items.get(0).id()), List.of(), List.of(),
                        null, null, K, false),
                List.of(new PositiveSeed(items.get(0).id(), true, false)),
                List.of(items.get(0).id()));
        assertThat(insufficient.collaborative().reason()).isEqualTo("insufficient_seeds");
        assertThat(insufficient.collaborative().applied()).isFalse();
    }

    @Test
    void coldStartUsersKeepDiscoveryAndDoNotFabricateScores() {
        EvaluationHarness harness = harness();
        SyntheticDataset dataset =
                SyntheticDatasetGenerator.generate(DatasetSpec.mediumSparse());
        harness.resetDatabase();
        harness.seed(dataset);

        UUID coldUser = dataset.coldUsers().iterator().next();
        RecommendationResponse response = harness.hybridService().recommend(
                coldUser,
                new RecommendationRequest(List.of(), List.of(), List.of(), null, null, K, true),
                List.of(),
                List.of());

        assertThat(response.strategy()).isEqualTo("discovery");
        assertThat(response.personalized()).isFalse();
        assertThat(response.collaborative().reason()).isEqualTo("no_positive_seeds");
        assertThat(response.collaborative().applied()).isFalse();
        assertThat(response.content()).isNotEmpty();
        assertThat(response.content()).allSatisfy(item -> {
            assertThat(item.score()).isNull();
            assertThat(item.signals().collaborativeApplied()).isFalse();
        });
    }

    @Test
    void duplicatePreferencesCollapseAndDiversityIsReportedNotAssumed() {
        EvaluationHarness harness = harness();
        SyntheticDataset dataset =
                SyntheticDatasetGenerator.generate(DatasetSpec.smallDense());
        harness.resetDatabase();
        harness.seed(dataset);

        SyntheticUser user = dataset.users().stream()
                .filter(candidate -> !dataset.coldUsers().contains(candidate.id()))
                .findFirst()
                .orElseThrow();
        UUID seed = user.trainLikes().getFirst();
        String category = dataset.items().stream()
                .filter(item -> item.id().equals(seed))
                .findFirst()
                .orElseThrow()
                .categorySlug();

        RecommendationResponse diversityOn = harness.contentService().recommend(
                new RecommendationRequest(
                        List.of(seed, seed, seed),
                        List.of(),
                        List.of(category, category, category),
                        null, null, K, true),
                List.of(seed, seed));

        assertThat(diversityOn.applied().positiveItemIds())
                .as("duplicate positive ids collapse")
                .containsExactly(seed);
        assertThat(diversityOn.applied().categoryPreferences())
                .as("duplicate category preferences collapse")
                .containsExactly(category);

        List<UUID> idsOn = diversityOn.content().stream()
                .map(item -> item.item().id())
                .toList();
        assertThat(idsOn).doesNotHaveDuplicates();
        assertThat(idsOn).allMatch(dataset.itemIds()::contains);

        RecommendationResponse diversityOff = harness.contentService().recommend(
                new RecommendationRequest(
                        List.of(seed), List.of(), List.of(category),
                        null, null, K, false),
                List.of(seed));
        List<UUID> idsOff = diversityOff.content().stream()
                .map(item -> item.item().id())
                .toList();
        assertThat(idsOff).doesNotHaveDuplicates();
        assertThat(idsOff).allMatch(dataset.itemIds()::contains);
        assertThat(idsOn.size()).isLessThanOrEqualTo(K);
        assertThat(idsOff.size()).isLessThanOrEqualTo(K);

        double onDiversity = EvaluationMetrics.intraListDiversity(
                idsOn, dataset.vectors());
        double offDiversity = EvaluationMetrics.intraListDiversity(
                idsOff, dataset.vectors());
        assertThat(onDiversity).isBetween(0.0, 2.0);
        assertThat(offDiversity).isBetween(0.0, 2.0);
        assertThat(diversityOn.diversityApplied()).isTrue();
        assertThat(diversityOff.diversityApplied()).isFalse();
        System.out.printf(java.util.Locale.ROOT,
                "[phase9-safeguard] dataset=%s duplicatesCollapsed=true "
                        + "diversityOn=%.4f diversityOff=%.4f idsOn=%d idsOff=%d%n",
                dataset.spec().name(), onDiversity, offDiversity,
                idsOn.size(), idsOff.size());
    }

    private void assertNoLeakage(SyntheticDataset dataset) {
        Set<String> databaseRows = new LinkedHashSet<>(jdbc.query(
                "SELECT user_id, catalog_item_id FROM user_item_feedback",
                (resultSet, rowNumber) -> resultSet.getObject("user_id", UUID.class)
                        + "|" + resultSet.getObject("catalog_item_id", UUID.class)));
        Set<String> trainRows = new LinkedHashSet<>();
        dataset.train().forEach(row -> trainRows.add(
                row.userId() + "|" + row.itemId()));
        assertThat(databaseRows).isEqualTo(trainRows);

        dataset.holdout().forEach((userId, items) -> items.forEach(item ->
                assertThat(databaseRows)
                        .as("holdout row %s|%s must not be persisted", userId, item)
                        .doesNotContain(userId + "|" + item)));
    }

    private static void assertDeterministic(
            Map<UUID, EvaluationHarness.StrategyOutput> first,
            Map<UUID, EvaluationHarness.StrategyOutput> second,
            DatasetSpec spec,
            String strategy) {
        assertThat(second.keySet()).isEqualTo(first.keySet());
        for (UUID userId : first.keySet()) {
            assertThat(second.get(userId).ids())
                    .as("%s / %s / %s determinism", spec.name(), strategy, userId)
                    .isEqualTo(first.get(userId).ids());
            assertThat(second.get(userId).collaborativeApplied())
                    .isEqualTo(first.get(userId).collaborativeApplied());
        }
    }

    private static void assertValid(StrategyResult result, SyntheticDataset dataset) {
        for (double value : List.of(
                result.precisionAtK(), result.recallAtK(), result.ndcgAtK(), result.mrr(),
                result.catalogCoverage(), result.userCoverage(),
                result.coldUserRecallAtK(), result.coldItemRecallAtK(),
                result.popularityGini(),
                result.popularityTopShare(), result.collaborativeAppliedRate())) {
            assertThat(value).isBetween(0.0, 1.0);
        }
        assertThat(result.intraListDiversity()).isBetween(0.0, 2.0);
        assertThat(result.meanReturned()).isBetween(0.0, (double) K);
        assertThat(result.dataset()).isEqualTo(dataset.spec().name());
    }

    private void like(UUID userId, UUID itemId) {
        jdbc.update("""
                INSERT INTO user_item_feedback (user_id, catalog_item_id, sentiment, saved)
                VALUES (?, ?, 'LIKE', false)
                """, userId, itemId);
    }
}

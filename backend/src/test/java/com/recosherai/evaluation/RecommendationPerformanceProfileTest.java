package com.recosherai.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.identity.persistence.PositiveSeed;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;

/**
 * Bounded performance profile. It reports p50/p95 wall-clock time and prepared
 * statement counts for each strategy on one synthetic dataset.
 *
 * <p>The test deliberately does not assert latency thresholds: CI hosts vary,
 * the JVM is cold, and a threshold would be a flaky quality signal. It asserts
 * only that samples exist, that every call issued at least one statement, and
 * that an identical repeated call is deterministic.</p>
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class RecommendationPerformanceProfileTest extends AbstractEvaluationIntegrationTest {

    private static final int K = 5;
    private static final int SAMPLED_USERS = 14;
    private static final int WARMUP_USERS = 3;
    private static final String HEADER =
            "dataset,strategy,samples,p50Ms,p95Ms,meanQueries,maxQueries,collaborativeAppliedRate";

    @AfterEach
    void cleanDatabase() {
        harness().resetDatabase();
    }

    @Test
    void reportsLatencyPercentilesAndQueryCounts() {
        SyntheticDataset dataset =
                SyntheticDatasetGenerator.generate(DatasetSpec.mediumSparse());
        CountingDataSource counting =
                new CountingDataSource(jdbc.getDataSource());
        EmbeddingProvider provider = new DeterministicEmbeddingProvider(
                embeddingProperties.model(),
                embeddingProperties.modelVersion(),
                embeddingProperties.dimensions());
        EvaluationHarness harness = new EvaluationHarness(
                new JdbcTemplate(counting),
                catalogItems,
                categories,
                provider,
                embeddingProperties,
                recommendationProperties,
                collaborativeProperties,
                hybridProperties);
        harness.resetDatabase();
        harness.seed(dataset);
        counting.reset();

        List<SyntheticUser> sampled = dataset.users().stream()
                .filter(user -> !dataset.coldUsers().contains(user.id()))
                .filter(user -> user.trainLikes().size() >= 2)
                .limit(SAMPLED_USERS)
                .toList();

        Map<String, List<Call>> calls = new LinkedHashMap<>();
        List<String> rows = new ArrayList<>();
        calls.put("discovery", sampled.stream()
                .map(user -> (Call) () -> new CallResult(
                        ids(harness.contentService().discovery(
                                null, K, true, false,
                                new com.recosherai.recommendation.api.RecommendationApplied(
                                        null, List.of(), List.of(), List.of(),
                                        null, null, true, 0))),
                        false))
                .toList());
        calls.put("content", sampled.stream()
                .map(user -> (Call) () -> new CallResult(
                        ids(harness.contentService().recommend(
                                request(user), engaged(user))),
                        false))
                .toList());
        calls.put("collaborative", sampled.stream()
                .map(user -> (Call) () -> new CallResult(
                        harness.runCollaborative(
                                user.id(), seeds(user), engaged(user), K).ids(),
                        false))
                .toList());
        calls.put("hybrid", sampled.stream()
                .map(user -> (Call) () -> {
                    RecommendationResponse response = harness.hybridService().recommend(
                            user.id(), request(user), seeds(user), engaged(user));
                    return new CallResult(
                            ids(response), response.collaborative().applied());
                })
                .toList());

        for (Map.Entry<String, List<Call>> entry : calls.entrySet()) {
            List<Sample> measured = new ArrayList<>();
            int collaborativeApplied = 0;
            for (int index = 0; index < entry.getValue().size(); index++) {
                if (index < WARMUP_USERS) {
                    entry.getValue().get(index).run();
                    continue;
                }
                counting.reset();
                long start = System.nanoTime();
                CallResult result = entry.getValue().get(index).run();
                long elapsed = System.nanoTime() - start;
                long statements = counting.statementCount();
                measured.add(new Sample(elapsed, statements));

                assertThat(statements)
                        .as("%s query count", entry.getKey())
                        .isPositive();
                assertThat(result.ids()).isNotNull();
                if (result.collaborativeApplied()) {
                    collaborativeApplied++;
                }
            }
            assertThat(measured).hasSize(SAMPLED_USERS - WARMUP_USERS);

            double p50 = percentile(measured, 0.50);
            double p95 = percentile(measured, 0.95);
            double meanQueries = measured.stream()
                    .mapToLong(Sample::statements)
                    .average()
                    .orElse(0.0);
            long maxQueries = measured.stream()
                    .mapToLong(Sample::statements)
                    .max()
                    .orElse(0L);
            double appliedRate = collaborativeApplied
                    / (double) Math.max(1, measured.size());

            assertThat(p50).isGreaterThanOrEqualTo(0.0);
            assertThat(p95).isGreaterThanOrEqualTo(p50);
            assertThat(meanQueries).isPositive();

            System.out.printf(Locale.ROOT,
                    "[phase9-perf] dataset=%s strategy=%s samples=%d p50Ms=%.2f "
                            + "p95Ms=%.2f meanQueries=%.2f maxQueries=%d "
                            + "collaborativeAppliedRate=%.2f%n",
                    dataset.spec().name(), entry.getKey(), measured.size(),
                    p50, p95, meanQueries, maxQueries, appliedRate);

            rows.add(String.join(",",
                    dataset.spec().name(),
                    entry.getKey(),
                    Integer.toString(measured.size()),
                    format(p50),
                    format(p95),
                    format(meanQueries),
                    Long.toString(maxQueries),
                    format(appliedRate)));
        }

        // A repeated identical request must return the same ranking. This is a
        // determinism guard, not a latency assertion.
        SyntheticUser repeat = sampled.getLast();
        List<UUID> first = ids(harness.hybridService().recommend(
                repeat.id(), request(repeat), seeds(repeat), engaged(repeat)));
        List<UUID> second = ids(harness.hybridService().recommend(
                repeat.id(), request(repeat), seeds(repeat), engaged(repeat)));
        assertThat(second).isEqualTo(first);

        EvaluationArtifacts.write("performance.csv", HEADER, rows);
    }

    private static RecommendationRequest request(SyntheticUser user) {
        return new RecommendationRequest(
                user.trainLikes().stream().limit(10).toList(),
                user.trainDislikes().stream().limit(10).toList(),
                List.of(),
                null,
                null,
                K,
                true);
    }

    private static List<PositiveSeed> seeds(SyntheticUser user) {
        return user.trainLikes().stream()
                .limit(10)
                .map(item -> new PositiveSeed(item, true, false))
                .toList();
    }

    private static List<UUID> engaged(SyntheticUser user) {
        List<UUID> engaged = new ArrayList<>(user.trainLikes());
        engaged.addAll(user.trainDislikes());
        return engaged;
    }

    private static List<UUID> ids(RecommendationResponse response) {
        return response.content().stream()
                .map(item -> item.item().id())
                .toList();
    }

    private static double percentile(List<Sample> samples, double fraction) {
        List<Long> sorted = samples.stream()
                .map(Sample::nanos)
                .sorted()
                .toList();
        int index = (int) Math.ceil(fraction * sorted.size()) - 1;
        index = Math.max(0, Math.min(sorted.size() - 1, index));
        return sorted.get(index) / 1_000_000.0;
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }

    @FunctionalInterface
    private interface Call {
        CallResult run();
    }

    private record CallResult(List<UUID> ids, boolean collaborativeApplied) {
    }

    private record Sample(long nanos, long statements) {
    }
}

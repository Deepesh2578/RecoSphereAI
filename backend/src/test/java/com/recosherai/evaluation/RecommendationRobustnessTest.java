package com.recosherai.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.recosherai.recommendation.config.CollaborativeProperties;
import com.recosherai.recommendation.config.HybridProperties;
import com.recosherai.recommendation.config.RecommendationProperties;

/**
 * Bounded sensitivity analysis. It reports how metrics and top-K overlap move
 * under alternate weights, support, floors, and MMR lambda. It does not choose
 * a winner and does not change production defaults.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class RecommendationRobustnessTest extends AbstractEvaluationIntegrationTest {

    private static final int K = 5;

    @Test
    void boundedSweepsReportStabilityWithoutChangingDefaults() {
        List<DatasetSpec> specs = List.of(
                DatasetSpec.popularitySkewed(),
                DatasetSpec.mediumSparse());
        List<String> rows = new ArrayList<>();
        String header = "dataset,variant,NDCG@K,R@K,catalogCoverage,gini,top10Share,"
                + "meanJaccardVsBaseline";

        for (DatasetSpec spec : specs) {
            long datasetStarted = System.nanoTime();
            SyntheticDataset dataset = SyntheticDatasetGenerator.generate(spec);
            EvaluationHarness harness = harness();
            harness.resetDatabase();
            harness.seed(dataset);
            long seeded = System.nanoTime();

            Map<UUID, EvaluationHarness.StrategyOutput> baselineOutputs =
                    harness.runHybrid(dataset, dataset.users(), K, true);
            StrategyResult baseline = harness.summarize(
                    dataset, "hybrid", baselineOutputs, K);
            assertThat(baseline.ndcgAtK()).isBetween(0.0, 1.0);
            long baselineDone = System.nanoTime();

            for (Variant variant : variants()) {
                EvaluationHarness tuned = harness.with(
                        variant.recommendation(),
                        variant.collaborative(),
                        variant.hybrid());
                Map<UUID, EvaluationHarness.StrategyOutput> outputs =
                        tuned.runHybrid(dataset, dataset.users(), K, true);
                StrategyResult result = tuned.summarize(dataset, "hybrid", outputs, K);
                double jaccard = meanJaccard(baselineOutputs, outputs);

                assertThat(result.ndcgAtK()).isBetween(0.0, 1.0);
                assertThat(result.recallAtK()).isBetween(0.0, 1.0);
                assertThat(result.catalogCoverage()).isBetween(0.0, 1.0);
                assertThat(jaccard).isBetween(0.0, 1.0);

                System.out.printf(java.util.Locale.ROOT,
                        "[phase9-robustness] dataset=%s variant=%s NDCG@%d=%.4f "
                                + "R@%d=%.4f catalogCoverage=%.4f gini=%.4f "
                                + "top10Share=%.4f jaccard=%.4f%n",
                        spec.name(), variant.name(), K, result.ndcgAtK(),
                        K, result.recallAtK(), result.catalogCoverage(),
                        result.popularityGini(), result.popularityTopShare(), jaccard);

                rows.add(String.join(",",
                        spec.name(),
                        variant.name(),
                        format(result.ndcgAtK()),
                        format(result.recallAtK()),
                        format(result.catalogCoverage()),
                        format(result.popularityGini()),
                        format(result.popularityTopShare()),
                        format(jaccard)));
            }
            System.out.printf(java.util.Locale.ROOT,
                    "[phase9-robustness] timing dataset=%s seedMs=%d baselineMs=%d "
                            + "variantsMs=%d totalMs=%d%n",
                    spec.name(),
                    (seeded - datasetStarted) / 1_000_000,
                    (baselineDone - seeded) / 1_000_000,
                    (System.nanoTime() - baselineDone) / 1_000_000,
                    (System.nanoTime() - datasetStarted) / 1_000_000);
        }

        EvaluationArtifacts.write("robustness.csv", header, rows);
    }

    private List<Variant> variants() {
        List<Variant> variants = new ArrayList<>();
        variants.add(new Variant("baseline",
                recommendationProperties, collaborativeProperties, hybridProperties));
        variants.add(new Variant("content-0.50",
                recommendationProperties, collaborativeProperties,
                new HybridProperties(0.50, 0.50)));
        variants.add(new Variant("content-0.80",
                recommendationProperties, collaborativeProperties,
                new HybridProperties(0.80, 0.20)));
        variants.add(new Variant("support-3",
                recommendationProperties,
                new CollaborativeProperties(
                        collaborativeProperties.minSupport() + 1,
                        collaborativeProperties.minSeeds(),
                        collaborativeProperties.saveWeight(),
                        collaborativeProperties.similarityFloor(),
                        collaborativeProperties.supportSmoothing(),
                        collaborativeProperties.maxFeedbackRows(),
                        collaborativeProperties.queryTimeoutSeconds(),
                        collaborativeProperties.candidateLimit()),
                hybridProperties));
        variants.add(new Variant("floor-0.00",
                recommendationProperties,
                new CollaborativeProperties(
                        collaborativeProperties.minSupport(),
                        collaborativeProperties.minSeeds(),
                        collaborativeProperties.saveWeight(),
                        0.00,
                        collaborativeProperties.supportSmoothing(),
                        collaborativeProperties.maxFeedbackRows(),
                        collaborativeProperties.queryTimeoutSeconds(),
                        collaborativeProperties.candidateLimit()),
                hybridProperties));
        variants.add(new Variant("floor-0.10",
                recommendationProperties,
                new CollaborativeProperties(
                        collaborativeProperties.minSupport(),
                        collaborativeProperties.minSeeds(),
                        collaborativeProperties.saveWeight(),
                        0.10,
                        collaborativeProperties.supportSmoothing(),
                        collaborativeProperties.maxFeedbackRows(),
                        collaborativeProperties.queryTimeoutSeconds(),
                        collaborativeProperties.candidateLimit()),
                hybridProperties));
        variants.add(new Variant("lambda-0.50",
                withLambda(recommendationProperties, 0.50),
                collaborativeProperties, hybridProperties));
        variants.add(new Variant("lambda-0.90",
                withLambda(recommendationProperties, 0.90),
                collaborativeProperties, hybridProperties));
        return variants;
    }

    private static RecommendationProperties withLambda(
            RecommendationProperties base, double lambda) {
        return new RecommendationProperties(
                base.candidateLimit(),
                base.defaultLimit(),
                base.maxLimit(),
                base.maxPositiveItems(),
                base.maxNegativeItems(),
                base.maxTextLength(),
                base.positiveWeight(),
                base.textWeight(),
                base.categoryWeight(),
                base.multiSourceBonus(),
                base.negativePenaltyWeight(),
                base.negativeSimilarityThreshold(),
                base.negativeSuppressionThreshold(),
                base.minSimilarity(),
                base.minZScore(),
                base.minCandidatesForZScore(),
                lambda,
                base.defaultDiversity());
    }

    private static double meanJaccard(
            Map<UUID, EvaluationHarness.StrategyOutput> baseline,
            Map<UUID, EvaluationHarness.StrategyOutput> variant) {
        List<Double> values = new ArrayList<>();
        for (UUID userId : baseline.keySet()) {
            EvaluationHarness.StrategyOutput left = baseline.get(userId);
            EvaluationHarness.StrategyOutput right = variant.get(userId);
            if (left == null || right == null) {
                continue;
            }
            values.add(EvaluationMetrics.jaccardAtK(left.ids(), right.ids(), K));
        }
        return values.isEmpty()
                ? 0.0
                : values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.4f", value);
    }

    private record Variant(
            String name,
            RecommendationProperties recommendation,
            CollaborativeProperties collaborative,
            HybridProperties hybrid) {
    }
}

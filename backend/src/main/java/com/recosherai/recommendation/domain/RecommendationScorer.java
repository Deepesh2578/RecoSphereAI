package com.recosherai.recommendation.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.recosherai.recommendation.config.RecommendationProperties;

/**
 * Deterministic, modular recommendation scoring.
 *
 * <p>All similarity components use cosine similarity from the same embedding
 * space, but each is first calibrated against the configured relevance floor:
 * {@code calibrated = clamp01((similarity - minSimilarity) / (1 - minSimilarity))}.
 * This keeps an unrelated cosine value from contributing positive credit and
 * avoids combining raw values whose practical ranges differ.</p>
 *
 * <p>The weighted average of the components that actually have evidence
 * produces the base score. A negative-preference penalty then multiplies the
 * base score. Candidates whose similarity to a negative item reaches the
 * suppression threshold are removed entirely, so negative feedback cannot
 * make unrelated items more relevant.</p>
 *
 * <p>Relevance gates are applied before scoring: an absolute cosine floor and,
 * when enough candidates have evidence, a z-score relative to the candidate
 * set. If the standard deviation is zero the relative gate is skipped because
 * every candidate carries the same evidence.</p>
 */
public final class RecommendationScorer {

    private static final double EPSILON = 1.0e-9;

    private static final Comparator<RecommendationCandidate> ORDER =
            Comparator.comparingDouble(RecommendationCandidate::score)
                    .reversed()
                    .thenComparing(
                            RecommendationCandidate::positiveSimilarity,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(
                            RecommendationCandidate::textSimilarity,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(
                            RecommendationCandidate::categoryMatch,
                            Comparator.reverseOrder())
                    .thenComparing(RecommendationCandidate::id);

    private RecommendationScorer() {
    }

    public static ScoringOutcome score(
            List<CandidateRow> rows,
            RecommendationProperties properties,
            Set<String> preferredCategories) {
        if (rows == null || rows.isEmpty()) {
            return new ScoringOutcome(List.of(), 0);
        }

        List<Double> evidenceValues = rows.stream()
                .map(RecommendationScorer::evidence)
                .filter(value -> value != null)
                .toList();
        GateStatistics statistics = GateStatistics.of(evidenceValues);

        List<RecommendationCandidate> scored = new ArrayList<>();
        int suppressed = 0;

        for (CandidateRow row : rows) {
            Double evidence = evidence(row);
            boolean hasPositive = row.positiveSimilarity() != null;
            boolean hasText = row.textSimilarity() != null;
            boolean categoryMatch = row.categorySlug() != null
                    && preferredCategories.contains(row.categorySlug());

            if (!hasPositive && !hasText && !categoryMatch) {
                continue;
            }

            if (evidence != null) {
                if (evidence < properties.minSimilarity()) {
                    continue;
                }
                if (statistics.applies(properties.minCandidatesForZScore())
                        && statistics.zScore(evidence) < properties.minZScore()) {
                    continue;
                }
            }

            double negativeFactor = negativeFactor(row.negativeSimilarity(), properties);
            if (row.negativeSimilarity() != null
                    && row.negativeSimilarity() >= properties.negativeSuppressionThreshold()) {
                suppressed++;
                continue;
            }

            double positiveComponent = row.positiveSimilarity() == null
                    ? 0.0
                    : calibrate(row.positiveSimilarity(), properties.minSimilarity());
            double textComponent = row.textSimilarity() == null
                    ? 0.0
                    : calibrate(row.textSimilarity(), properties.minSimilarity());

            double weighted = 0.0;
            double weightSum = 0.0;
            if (positiveComponent > 0.0) {
                weighted += properties.positiveWeight() * positiveComponent;
                weightSum += properties.positiveWeight();
            }
            if (textComponent > 0.0) {
                weighted += properties.textWeight() * textComponent;
                weightSum += properties.textWeight();
            }
            if (categoryMatch) {
                weighted += properties.categoryWeight();
                weightSum += properties.categoryWeight();
            }
            if (positiveComponent > 0.0 && textComponent > 0.0) {
                weighted += properties.multiSourceBonus();
                weightSum += properties.multiSourceBonus();
            }
            if (weightSum <= 0.0) {
                continue;
            }

            double base = weighted / weightSum;
            double score = base * (1.0 - properties.negativePenaltyWeight() * negativeFactor);
            if (score <= 0.0) {
                continue;
            }

            EnumSet<CandidateSource> sources = EnumSet.noneOf(CandidateSource.class);
            if (positiveComponent > 0.0) {
                sources.add(CandidateSource.POSITIVE_ITEM);
            }
            if (textComponent > 0.0) {
                sources.add(CandidateSource.TEXT_PREFERENCE);
            }
            if (categoryMatch) {
                sources.add(CandidateSource.CATEGORY_PREFERENCE);
            }

            scored.add(new RecommendationCandidate(
                    row.id(),
                    row.title(),
                    row.categorySlug(),
                    row.releaseYear(),
                    score,
                    row.positiveSimilarity(),
                    row.textSimilarity(),
                    row.negativeSimilarity(),
                    row.bestPositiveItemId(),
                    row.bestNegativeItemId(),
                    categoryMatch,
                    Set.copyOf(sources),
                    negativeFactor,
                    false));
        }

        scored.sort(ORDER);
        return new ScoringOutcome(List.copyOf(scored), suppressed);
    }

    static double calibrate(double similarity, double floor) {
        if (similarity <= floor) {
            return 0.0;
        }
        return Math.min(1.0, Math.max(0.0, (similarity - floor) / (1.0 - floor)));
    }

    static double negativeFactor(
            Double negativeSimilarity, RecommendationProperties properties) {
        if (negativeSimilarity == null) {
            return 0.0;
        }
        return calibrate(negativeSimilarity, properties.negativeSimilarityThreshold());
    }

    private static Double evidence(CandidateRow row) {
        if (row.positiveSimilarity() == null) {
            return row.textSimilarity();
        }
        if (row.textSimilarity() == null) {
            return row.positiveSimilarity();
        }
        return Math.max(row.positiveSimilarity(), row.textSimilarity());
    }

    private record GateStatistics(double mean, double standardDeviation, int count) {

        static GateStatistics of(List<Double> values) {
            if (values.isEmpty()) {
                return new GateStatistics(0.0, 0.0, 0);
            }
            double mean = values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
            double variance = values.stream()
                    .mapToDouble(value -> (value - mean) * (value - mean))
                    .average()
                    .orElse(0.0);
            return new GateStatistics(mean, Math.sqrt(variance), values.size());
        }

        boolean applies(int minimumCandidates) {
            return count >= minimumCandidates && standardDeviation > EPSILON;
        }

        double zScore(double value) {
            if (standardDeviation <= EPSILON) {
                return 0.0;
            }
            return (value - mean) / standardDeviation;
        }
    }
}

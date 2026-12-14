package com.recosherai.evaluation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shared metric definitions for the Phase 9 evaluation harness.
 *
 * <p>All relevance judgments are binary and constructed from held-out
 * interactions. These are ranking-quality metrics on synthetic data, not
 * business metrics and not a production benchmark.</p>
 */
public final class EvaluationMetrics {

    private EvaluationMetrics() {
    }

    public static int hits(List<UUID> ranked, Set<UUID> relevant, int k) {
        int limit = Math.min(Math.max(k, 0), ranked.size());
        int hits = 0;
        for (int index = 0; index < limit; index++) {
            if (relevant.contains(ranked.get(index))) {
                hits++;
            }
        }
        return hits;
    }

    public static double precisionAtK(List<UUID> ranked, Set<UUID> relevant, int k) {
        if (k <= 0) {
            return 0.0;
        }
        return hits(ranked, relevant, k) / (double) k;
    }

    public static double recallAtK(List<UUID> ranked, Set<UUID> relevant, int k) {
        if (relevant.isEmpty()) {
            return 0.0;
        }
        return hits(ranked, relevant, k) / (double) relevant.size();
    }

    public static double ndcgAtK(List<UUID> ranked, Set<UUID> relevant, int k) {
        if (relevant.isEmpty() || k <= 0) {
            return 0.0;
        }
        double dcg = 0.0;
        int limit = Math.min(k, ranked.size());
        for (int index = 0; index < limit; index++) {
            if (relevant.contains(ranked.get(index))) {
                dcg += 1.0 / (Math.log(index + 2.0) / Math.log(2.0));
            }
        }
        int idealHits = Math.min(relevant.size(), k);
        double idcg = 0.0;
        for (int index = 0; index < idealHits; index++) {
            idcg += 1.0 / (Math.log(index + 2.0) / Math.log(2.0));
        }
        return idcg == 0.0 ? 0.0 : dcg / idcg;
    }

    public static double reciprocalRank(List<UUID> ranked, Set<UUID> relevant, int k) {
        int limit = Math.min(Math.max(k, 0), ranked.size());
        for (int index = 0; index < limit; index++) {
            if (relevant.contains(ranked.get(index))) {
                return 1.0 / (index + 1);
            }
        }
        return 0.0;
    }

    /**
     * Mean pairwise {@code 1 - cosine} over the returned items. Users with
     * fewer than two items or missing vectors are skipped by the caller.
     */
    public static double intraListDiversity(
            List<UUID> ranked, Map<UUID, float[]> vectors) {
        if (ranked.size() < 2 || vectors.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        int pairs = 0;
        for (int left = 0; left < ranked.size(); left++) {
            for (int right = left + 1; right < ranked.size(); right++) {
                float[] first = vectors.get(ranked.get(left));
                float[] second = vectors.get(ranked.get(right));
                if (first == null || second == null) {
                    continue;
                }
                total += 1.0 - cosine(first, second);
                pairs++;
            }
        }
        return pairs == 0 ? 0.0 : total / pairs;
    }

    public static double jaccardAtK(List<UUID> left, List<UUID> right, int k) {
        Set<UUID> leftSet = new LinkedHashSet<>(left.subList(0, Math.min(k, left.size())));
        Set<UUID> rightSet = new LinkedHashSet<>(right.subList(0, Math.min(k, right.size())));
        if (leftSet.isEmpty() && rightSet.isEmpty()) {
            return 1.0;
        }
        Set<UUID> union = new LinkedHashSet<>(leftSet);
        union.addAll(rightSet);
        Set<UUID> intersection = new LinkedHashSet<>(leftSet);
        intersection.retainAll(rightSet);
        return union.isEmpty() ? 0.0 : intersection.size() / (double) union.size();
    }

    /**
     * Gini coefficient over item recommendation counts. 0 means every item is
     * recommended equally often; values near 1 mean concentration.
     */
    public static double gini(List<Double> values) {
        if (values.isEmpty()) {
            return 0.0;
        }
        double sum = values.stream().mapToDouble(Double::doubleValue).sum();
        if (sum <= 0.0) {
            return 0.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        double weighted = 0.0;
        for (int index = 0; index < sorted.size(); index++) {
            weighted += (index + 1.0) * sorted.get(index);
        }
        int count = sorted.size();
        return Math.max(0.0, Math.min(1.0,
                (2.0 * weighted) / (count * sum) - (count + 1.0) / count));
    }

    /**
     * Share of all recommendation slots taken by the most-recommended
     * {@code fraction} of items.
     */
    public static double topShare(List<Double> counts, double fraction) {
        if (counts.isEmpty() || fraction <= 0.0) {
            return 0.0;
        }
        double total = counts.stream().mapToDouble(Double::doubleValue).sum();
        if (total <= 0.0) {
            return 0.0;
        }
        List<Double> sorted = new ArrayList<>(counts);
        sorted.sort(Comparator.reverseOrder());
        int top = Math.max(1, (int) Math.ceil(sorted.size() * Math.min(1.0, fraction)));
        double selected = 0.0;
        for (int index = 0; index < Math.min(top, sorted.size()); index++) {
            selected += sorted.get(index);
        }
        return selected / total;
    }

    public static double cosine(float[] left, float[] right) {
        int length = Math.min(left.length, right.length);
        if (length == 0 || left.length != right.length) {
            return 0.0;
        }
        double dot = 0.0;
        double leftNorm = 0.0;
        double rightNorm = 0.0;
        for (int index = 0; index < length; index++) {
            dot += (double) left[index] * right[index];
            leftNorm += (double) left[index] * left[index];
            rightNorm += (double) right[index] * right[index];
        }
        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}

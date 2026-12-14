package com.recosherai.evaluation;

import java.util.List;
import java.util.Map;

public record StrategyResult(
        String dataset,
        String strategy,
        int users,
        int usersWithHoldout,
        double precisionAtK,
        double recallAtK,
        double ndcgAtK,
        double mrr,
        double catalogCoverage,
        double userCoverage,
        int coldUsersWithHoldout,
        double coldUserRecallAtK,
        int coldItemsInHoldout,
        double coldItemRecallAtK,
        double intraListDiversity,
        double popularityGini,
        double popularityTopShare,
        double meanReturned,
        double collaborativeAppliedRate,
        Map<String, SegmentResult> densitySegments) {

    public record SegmentResult(String label, int users, double precisionAtK, double recallAtK) {
    }

    public String csvHeader() {
        return "dataset,strategy,users,usersWithHoldout,P@K,R@K,NDCG@K,MRR,"
                + "catalogCoverage,userCoverage,coldUsersWithHoldout,coldUserRecall@K,"
                + "coldItemsInHoldout,coldItemRecall@K,diversity,gini,top10Share,"
                + "meanReturned,collaborativeAppliedRate";
    }

    public String csvRow() {
        return String.join(",",
                dataset,
                strategy,
                Integer.toString(users),
                Integer.toString(usersWithHoldout),
                format(precisionAtK),
                format(recallAtK),
                format(ndcgAtK),
                format(mrr),
                format(catalogCoverage),
                format(userCoverage),
                Integer.toString(coldUsersWithHoldout),
                format(coldUserRecallAtK),
                Integer.toString(coldItemsInHoldout),
                format(coldItemRecallAtK),
                format(intraListDiversity),
                format(popularityGini),
                format(popularityTopShare),
                format(meanReturned),
                format(collaborativeAppliedRate));
    }

    public String logLine(int k) {
        return "dataset=" + dataset
                + " strategy=" + strategy
                + " users=" + users
                + " P@" + k + "=" + format(precisionAtK)
                + " R@" + k + "=" + format(recallAtK)
                + " NDCG@" + k + "=" + format(ndcgAtK)
                + " MRR=" + format(mrr)
                + " catalogCoverage=" + format(catalogCoverage)
                + " userCoverage=" + format(userCoverage)
                + " coldUserRecall=" + format(coldUserRecallAtK)
                + " coldItemRecall=" + format(coldItemRecallAtK)
                + " diversity=" + format(intraListDiversity)
                + " gini=" + format(popularityGini)
                + " top10Share=" + format(popularityTopShare)
                + " collaborativeRate=" + format(collaborativeAppliedRate);
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.4f", value);
    }
}

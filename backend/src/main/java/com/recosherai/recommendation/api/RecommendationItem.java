package com.recosherai.recommendation.api;

import java.util.List;

import com.recosherai.catalog.api.CatalogItemSummary;

/**
 * One recommendation. Discovery results have a null score because no
 * preference-based relevance was computed; returning a made-up score would
 * overstate the evidence.
 */
public record RecommendationItem(
        CatalogItemSummary item,
        int rank,
        Double score,
        RecommendationSignals signals,
        List<String> reasons) {
}

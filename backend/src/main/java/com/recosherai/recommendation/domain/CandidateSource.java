package com.recosherai.recommendation.domain;

/**
 * A retrieval signal that contributed to a recommendation. The enum is used
 * for API metadata and deterministic explanation text, never for ranking
 * arithmetic by itself.
 */
public enum CandidateSource {
    POSITIVE_ITEM("similar to a positive item"),
    TEXT_PREFERENCE("declared text preference"),
    CATEGORY_PREFERENCE("preferred category"),
    COLLABORATIVE("aggregate explicit-feedback co-preference"),
    DISCOVERY("catalog discovery");

    private final String label;

    CandidateSource(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

package com.recosherai.search.api;

/**
 * Grounded retrieval signals for one result. Values are copied from the
 * retrievers' actual output; nothing is estimated.
 */
public record SearchSignals(
        boolean semantic,
        boolean lexical,
        Integer semanticRank,
        Integer lexicalRank,
        Double semanticSimilarity,
        Double lexicalScore) {
}

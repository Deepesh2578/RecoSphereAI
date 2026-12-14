package com.recosherai.search.domain;

import java.util.UUID;

/**
 * A deduplicated candidate after reciprocal rank fusion.
 *
 * <p>The rank and score fields are the actual retrieval signals. Explanations
 * are generated only from these values; nothing is inferred or invented.</p>
 */
public record FusedCandidate(
        UUID id,
        double score,
        Integer semanticRank,
        Integer lexicalRank,
        Double semanticScore,
        Double lexicalScore) {

    public boolean matchedSemantically() {
        return semanticRank != null;
    }

    public boolean matchedLexically() {
        return lexicalRank != null;
    }
}

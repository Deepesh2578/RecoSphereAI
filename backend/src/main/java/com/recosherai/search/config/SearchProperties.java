package com.recosherai.search.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration for hybrid catalog search.
 *
 * <p>Candidate limits are applied to each retriever independently before
 * reciprocal rank fusion. The fused result set is therefore bounded, which is
 * deliberate: at the current catalog size exact retrieval is both fast and
 * cheap, and a bounded candidate set keeps latency predictable.</p>
 */
@ConfigurationProperties(prefix = "recosphere.search")
public record SearchProperties(
        @DefaultValue("60") int fusionConstant,
        @DefaultValue("50") int candidateLimit,
        @DefaultValue("10") int defaultPageSize,
        @DefaultValue("50") int maxPageSize,
        @DefaultValue("200") int maxQueryLength) {

    public SearchProperties {
        if (fusionConstant < 1) {
            throw new IllegalArgumentException(
                    "recosphere.search.fusion-constant must be positive");
        }
        if (candidateLimit < 1) {
            throw new IllegalArgumentException(
                    "recosphere.search.candidate-limit must be positive");
        }
        if (defaultPageSize < 1 || maxPageSize < 1) {
            throw new IllegalArgumentException(
                    "recosphere.search.default-page-size and max-page-size must be positive");
        }
        if (defaultPageSize > maxPageSize) {
            throw new IllegalArgumentException(
                    "recosphere.search.default-page-size must not exceed max-page-size");
        }
        if (maxQueryLength < 1) {
            throw new IllegalArgumentException(
                    "recosphere.search.max-query-length must be positive");
        }
    }
}

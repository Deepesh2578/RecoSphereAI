package com.recosherai.identity.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bounds and switches for stored-preference recommendations.
 */
@ConfigurationProperties(prefix = "recosphere.personalization")
public record PersonalizationProperties(
        @DefaultValue("10") int maxPositiveItems,
        @DefaultValue("10") int maxNegativeItems,
        @DefaultValue("6") int maxCategoryPreferences,
        @DefaultValue("500") int maxTextLength,
        @DefaultValue("200") int maxExclusions,
        @DefaultValue("true") boolean excludeEngagedItems) {

    public PersonalizationProperties {
        if (maxPositiveItems < 1 || maxNegativeItems < 1
                || maxCategoryPreferences < 1 || maxTextLength < 1
                || maxExclusions < 1) {
            throw new IllegalArgumentException(
                    "Personalization bounds must be positive");
        }
        if (maxPositiveItems > 10 || maxNegativeItems > 10) {
            throw new IllegalArgumentException(
                    "Personalization item limits must not exceed the recommendation API limit of 10");
        }
        if (maxCategoryPreferences > 6) {
            throw new IllegalArgumentException(
                    "Personalization category limit must not exceed the recommendation API limit of 6");
        }
        if (maxTextLength > 500) {
            throw new IllegalArgumentException(
                    "Personalization text limit must not exceed the recommendation API limit of 500");
        }
    }
}

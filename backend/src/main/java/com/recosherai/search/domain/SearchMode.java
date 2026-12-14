package com.recosherai.search.domain;

import java.util.Locale;

/**
 * Supported retrieval modes. {@code HYBRID} is the default and fuses
 * independent semantic and lexical rankings with reciprocal rank fusion.
 */
public enum SearchMode {
    HYBRID("hybrid"),
    SEMANTIC("semantic"),
    LEXICAL("lexical");

    private final String wireName;

    SearchMode(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    public boolean includesSemantic() {
        return this != LEXICAL;
    }

    public boolean includesLexical() {
        return this != SEMANTIC;
    }

    public static SearchMode parse(String value) {
        if (value == null || value.isBlank()) {
            return HYBRID;
        }

        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (SearchMode mode : values()) {
            if (mode.wireName.equals(normalized)) {
                return mode;
            }
        }

        throw new IllegalArgumentException(
                "Unsupported search mode '" + value.trim()
                        + "'. Allowed: hybrid, semantic, lexical");
    }
}

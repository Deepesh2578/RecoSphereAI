package com.recosherai.embedding.input;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.StringJoiner;

import org.springframework.stereotype.Component;

import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.persistence.CatalogEmbeddingCandidate;

/**
 * Builds the deterministic text that is embedded for a catalog item.
 *
 * <p>Included fields: title, category name, release year, sorted tags, and
 * description. Excluded fields: id, active flag, timestamps, and any
 * request/user metadata, because they are unstable or irrelevant to
 * similarity.</p>
 *
 * <p>Whitespace is collapsed, long input is deterministically truncated at a
 * word boundary, and the SHA-256 hash is computed over the final text. The
 * hash is the change-detection signal used to skip unchanged items.</p>
 */
@Component
public class EmbeddingInputBuilder {

    private final int maxCharacters;

    public EmbeddingInputBuilder(EmbeddingProperties properties) {
        this.maxCharacters = properties.maxInputCharacters();
    }

    public EmbeddingInput build(CatalogEmbeddingCandidate candidate) {
        StringJoiner lines = new StringJoiner("\n");
        lines.add("Title: " + normalize(candidate.title()));
        lines.add("Category: " + normalize(candidate.categoryName()));

        if (candidate.releaseYear() != null) {
            lines.add("Release year: " + candidate.releaseYear());
        }

        String tags = candidate.tags().isEmpty()
                ? "(none)"
                : String.join(", ", candidate.tags());
        lines.add("Tags: " + tags);

        String description = normalize(candidate.description());
        if (!description.isEmpty()) {
            lines.add("Description: " + description);
        }

        String text = lines.toString();
        boolean truncated = false;
        if (text.length() > maxCharacters) {
            text = truncateAtWordBoundary(text, maxCharacters);
            truncated = true;
        }

        return new EmbeddingInput(text, sha256(text), truncated);
    }

    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("\\s+", " ").trim();
    }

    static String truncateAtWordBoundary(String text, int maxCharacters) {
        String candidate = text.substring(0, maxCharacters);
        int lastSpace = candidate.lastIndexOf(' ');
        int lastNewline = candidate.lastIndexOf('\n');
        int boundary = Math.max(lastSpace, lastNewline);
        // Only cut at a word boundary when that keeps most of the budget.
        if (boundary >= maxCharacters / 2) {
            candidate = candidate.substring(0, boundary);
        }
        return candidate.stripTrailing();
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).toLowerCase(Locale.ROOT);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}

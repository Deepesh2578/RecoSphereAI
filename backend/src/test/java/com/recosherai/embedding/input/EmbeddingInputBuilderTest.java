package com.recosherai.embedding.input;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.recosherai.embedding.EmbeddingTestFixtures;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.persistence.CatalogEmbeddingCandidate;

class EmbeddingInputBuilderTest {

    private final EmbeddingInputBuilder builder =
            new EmbeddingInputBuilder(EmbeddingTestFixtures.properties(8, 0));

    @Test
    void buildsDeterministicInputFromStableCatalogFields() {
        CatalogEmbeddingCandidate candidate = new CatalogEmbeddingCandidate(
                UUID.randomUUID(),
                "  The   Signal ",
                "A\tstory\nabout signals.",
                "Movies",
                2024,
                List.of("drama", "sci-fi"),
                true,
                Instant.parse("2026-12-13T00:00:00Z"));

        EmbeddingInput input = builder.build(candidate);

        assertThat(input.text()).isEqualTo("""
                Title: The Signal
                Category: Movies
                Release year: 2024
                Tags: drama, sci-fi
                Description: A story about signals.""");
        assertThat(input.contentHash()).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(input.truncated()).isFalse();
    }

    @Test
    void handlesMissingOptionalFieldsWithoutFailing() {
        CatalogEmbeddingCandidate candidate = new CatalogEmbeddingCandidate(
                UUID.randomUUID(),
                "Minimal Item",
                null,
                "Books",
                null,
                List.of(),
                true,
                Instant.parse("2026-12-13T00:00:00Z"));

        EmbeddingInput input = builder.build(candidate);

        assertThat(input.text()).isEqualTo("""
                Title: Minimal Item
                Category: Books
                Tags: (none)""");
        assertThat(input.contentHash()).isNotBlank();
    }

    @Test
    void sameContentProducesSameHashAndChangedContentChangesIt() {
        CatalogEmbeddingCandidate first = EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "Stable Title");
        CatalogEmbeddingCandidate same = new CatalogEmbeddingCandidate(
                first.id(),
                first.title(),
                first.description(),
                first.categoryName(),
                first.releaseYear(),
                first.tags(),
                false,
                Instant.parse("2030-01-01T00:00:00Z"));
        CatalogEmbeddingCandidate changed = new CatalogEmbeddingCandidate(
                first.id(),
                "Changed Title",
                first.description(),
                first.categoryName(),
                first.releaseYear(),
                first.tags(),
                true,
                first.updatedAt());

        assertThat(builder.build(first).contentHash())
                .isEqualTo(builder.build(same).contentHash());
        assertThat(builder.build(changed).contentHash())
                .isNotEqualTo(builder.build(first).contentHash());
    }

    @Test
    void longInputIsTruncatedAtAWordBoundaryDeterministically() {
        EmbeddingProperties small = new EmbeddingProperties(
                "nomic-embed-text", "v1.5", 768, "http://127.0.0.1:11434",
                Duration.ofSeconds(1), Duration.ofSeconds(1), 80, 1, 1, 0, 1);
        EmbeddingInputBuilder smallBuilder = new EmbeddingInputBuilder(small);

        CatalogEmbeddingCandidate candidate = new CatalogEmbeddingCandidate(
                UUID.randomUUID(),
                "Long Item",
                "word ".repeat(60),
                "Movies",
                2024,
                List.of("tag"),
                true,
                Instant.parse("2026-12-13T00:00:00Z"));

        EmbeddingInput first = smallBuilder.build(candidate);
        EmbeddingInput second = smallBuilder.build(candidate);

        assertThat(first.truncated()).isTrue();
        assertThat(first.text().length()).isLessThanOrEqualTo(80);
        assertThat(first.text()).doesNotEndWith(" ");
        assertThat(first.text()).isEqualTo(second.text());
        assertThat(first.contentHash()).isEqualTo(second.contentHash());
    }

    @Test
    void hashIsLowercaseSha256() {
        String hash = EmbeddingInputBuilder.sha256("abc");

        assertThat(hash).isEqualTo(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}

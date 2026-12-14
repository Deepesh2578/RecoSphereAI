package com.recosherai.embedding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.recosherai.embedding.EmbeddingTestFixtures;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.input.EmbeddingInput;
import com.recosherai.embedding.input.EmbeddingInputBuilder;
import com.recosherai.embedding.persistence.CatalogEmbeddingCandidate;
import com.recosherai.embedding.persistence.CatalogEmbeddingRepository;
import com.recosherai.embedding.persistence.EmbeddingStatus;
import com.recosherai.embedding.persistence.StoredEmbedding;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.embedding.provider.EmbeddingProviderException;

@ExtendWith(MockitoExtension.class)
class CatalogEmbeddingServiceTest {

    private static final String MODEL = EmbeddingTestFixtures.MODEL;
    private static final String VERSION = EmbeddingTestFixtures.MODEL_VERSION;

    @Mock
    private CatalogEmbeddingCandidateReader reader;

    @Mock
    private CatalogEmbeddingRepository repository;

    private RecordingProvider provider;
    private EmbeddingInputBuilder inputBuilder;

    @BeforeEach
    void setUp() {
        provider = new RecordingProvider();
        inputBuilder = new EmbeddingInputBuilder(EmbeddingTestFixtures.properties(8, 0));
        lenient().when(repository.find(any(), anyString(), anyString()))
                .thenReturn(Optional.empty());
    }

    @Test
    void skipsUnchangedContentWithoutCallingProvider() {
        CatalogEmbeddingCandidate candidate = EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "Unchanged");
        EmbeddingInput input = inputBuilder.build(candidate);
        whenCandidates(candidate);
        when(repository.find(candidate.id(), MODEL, VERSION))
                .thenReturn(Optional.of(ready(candidate.id(), input.contentHash())));

        EmbeddingRunResult result = service(8, 0).run(10, false, false);

        assertThat(result.candidates()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.embedded()).isZero();
        assertThat(provider.batches).isEmpty();
        verify(repository, never()).upsertReady(
                any(), anyString(), anyString(), anyInt(), anyString(), any());
    }

    @Test
    void reembedsChangedContentAndPersistsNewHash() {
        CatalogEmbeddingCandidate candidate = EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "Changed");
        EmbeddingInput input = inputBuilder.build(candidate);
        whenCandidates(candidate);
        when(repository.find(candidate.id(), MODEL, VERSION))
                .thenReturn(Optional.of(ready(candidate.id(), "a".repeat(64))));

        EmbeddingRunResult result = service(8, 0).run(10, false, false);

        assertThat(result.embedded()).isEqualTo(1);
        assertThat(result.skipped()).isZero();

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(repository).upsertReady(
                eq(candidate.id()), eq(MODEL), eq(VERSION), eq(768),
                hash.capture(), any(float[].class));
        assertThat(hash.getValue()).isEqualTo(input.contentHash());
    }

    @Test
    void forceReembedsEvenWhenHashMatches() {
        CatalogEmbeddingCandidate candidate = EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "Forced");
        whenCandidates(candidate);

        EmbeddingRunResult result = service(8, 0).run(10, false, true);

        assertThat(result.embedded()).isEqualTo(1);
        assertThat(result.skipped()).isZero();
        assertThat(provider.batches).hasSize(1);
    }

    @Test
    void failedProviderDoesNotOverwriteExistingValidEmbedding() {
        CatalogEmbeddingCandidate candidate = EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "Protected");
        whenCandidates(candidate);
        provider.failures.add(new EmbeddingProviderException("provider down"));

        EmbeddingRunResult result = service(8, 0).run(10, false, true);

        assertThat(result.embedded()).isZero();
        assertThat(result.failed()).isEqualTo(1);
        verify(repository, never()).upsertReady(
                any(), anyString(), anyString(), anyInt(), anyString(), any());
        verify(repository).recordFailure(
                eq(candidate.id()), eq(MODEL), eq(VERSION), eq(768),
                contains("provider down"));
    }

    @Test
    void failedRowTransitionsToReadyAfterSuccessfulRetry() {
        CatalogEmbeddingCandidate candidate = EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "Recovered");
        whenCandidates(candidate);
        when(repository.find(candidate.id(), MODEL, VERSION))
                .thenReturn(Optional.of(new StoredEmbedding(
                        candidate.id(), MODEL, VERSION, 768, null,
                        EmbeddingStatus.FAILED, "previous failure",
                        Instant.now(), Instant.now())));

        EmbeddingRunResult result = service(8, 0).run(10, false, false);

        assertThat(result.embedded()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(repository).upsertReady(
                eq(candidate.id()), eq(MODEL), eq(VERSION), eq(768),
                anyString(), any(float[].class));
    }

    @Test
    void enforcesBatchBoundaries() {
        List<CatalogEmbeddingCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            candidates.add(EmbeddingTestFixtures.candidate(
                    UUID.randomUUID(), "Item " + index));
        }
        when(reader.load(anyString(), anyString(), anyInt(), anyBoolean()))
                .thenReturn(candidates);

        EmbeddingRunResult result = service(2, 0).run(10, false, false);

        assertThat(result.embedded()).isEqualTo(5);
        assertThat(provider.batches).hasSize(3);
        assertThat(provider.batches.stream().map(List::size).toList())
                .containsExactly(2, 2, 1);
    }

    @Test
    void retriesTransientProviderFailuresUpToConfiguredLimit() {
        whenCandidates(EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "Retried"));
        provider.failures.add(new EmbeddingProviderException("temporary"));

        EmbeddingRunResult result = service(8, 1).run(10, false, false);

        assertThat(result.embedded()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        assertThat(provider.batches).hasSize(2);
    }

    @Test
    void doesNotRetryWhenRetryAttemptsAreZero() {
        CatalogEmbeddingCandidate candidate = EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "No retry");
        whenCandidates(candidate);
        provider.failures.add(new EmbeddingProviderException("permanent"));

        EmbeddingRunResult result = service(8, 0).run(10, false, false);

        assertThat(result.failed()).isEqualTo(1);
        assertThat(provider.batches).hasSize(1);
        verify(repository).recordFailure(
                eq(candidate.id()), eq(MODEL), eq(VERSION), eq(768),
                contains("permanent"));
    }

    @Test
    void recordsPersistenceFailuresWithoutCountingThemAsEmbedded() {
        CatalogEmbeddingCandidate candidate = EmbeddingTestFixtures.candidate(
                UUID.randomUUID(), "Persistence failure");
        whenCandidates(candidate);
        org.mockito.Mockito.doThrow(new IllegalStateException("db write failed"))
                .when(repository).upsertReady(
                        any(), anyString(), anyString(), anyInt(), anyString(), any());

        EmbeddingRunResult result = service(8, 0).run(10, false, false);

        assertThat(result.embedded()).isZero();
        assertThat(result.failed()).isEqualTo(1);
        verify(repository).recordFailure(
                eq(candidate.id()), eq(MODEL), eq(VERSION), eq(768),
                contains("db write failed"));
    }

    @Test
    void rejectsLimitsOutsideTheAllowedRange() {
        assertThatThrownBy(() -> service(8, 0).run(0, false, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1 and 100");
        assertThatThrownBy(() -> service(8, 0).run(101, false, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1 and 100");
        verifyNoInteractions(reader);
    }

    @Test
    void summaryReportsReadyFailedAndMissingCounts() {
        org.mockito.Mockito.when(repository.countByStatus(MODEL, VERSION, EmbeddingStatus.READY))
                .thenReturn(3L);
        org.mockito.Mockito.when(repository.countByStatus(MODEL, VERSION, EmbeddingStatus.FAILED))
                .thenReturn(1L);
        org.mockito.Mockito.when(repository.countCatalogItems(false)).thenReturn(10L);
        org.mockito.Mockito.when(repository.countCatalogItems(true)).thenReturn(8L);

        EmbeddingStatusSummary summary = service(8, 0).summary();

        assertThat(summary.ready()).isEqualTo(3);
        assertThat(summary.failed()).isEqualTo(1);
        assertThat(summary.missing()).isEqualTo(6);
        assertThat(summary.totalCatalogItems()).isEqualTo(10);
        assertThat(summary.activeCatalogItems()).isEqualTo(8);
    }

    @Test
    void metadataNotFoundIsReported() {
        UUID id = UUID.randomUUID();
        org.mockito.Mockito.when(repository.find(id, MODEL, VERSION))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service(8, 0).metadata(id))
                .isInstanceOf(EmbeddingNotFoundException.class)
                .hasMessageContaining(id.toString());
    }

    private CatalogEmbeddingService service(int batchSize, int retryAttempts) {
        EmbeddingProperties properties =
                EmbeddingTestFixtures.properties(batchSize, retryAttempts);
        return new CatalogEmbeddingService(
                reader, repository, provider,
                new EmbeddingInputBuilder(properties), properties);
    }

    private void whenCandidates(CatalogEmbeddingCandidate... candidates) {
        org.mockito.Mockito.when(reader.load(anyString(), anyString(), anyInt(), anyBoolean()))
                .thenReturn(List.of(candidates));
    }

    private static StoredEmbedding ready(UUID id, String hash) {
        return new StoredEmbedding(
                id, MODEL, VERSION, 768, hash, EmbeddingStatus.READY,
                null, Instant.now(), Instant.now());
    }

    private static final class RecordingProvider implements EmbeddingProvider {

        private final List<List<String>> batches = new ArrayList<>();
        private final Deque<RuntimeException> failures = new ArrayDeque<>();
        private final EmbeddingModelDescriptor descriptor = new EmbeddingModelDescriptor(
                MODEL, VERSION, MODEL + ":" + VERSION, 768, 16, 6000);

        @Override
        public List<float[]> embedBatch(List<String> inputs) {
            batches.add(List.copyOf(inputs));
            if (!failures.isEmpty()) {
                throw failures.removeFirst();
            }
            return inputs.stream()
                    .map(input -> EmbeddingTestFixtures.vector(0.1f))
                    .toList();
        }

        @Override
        public EmbeddingModelDescriptor descriptor() {
            return descriptor;
        }
    }
}

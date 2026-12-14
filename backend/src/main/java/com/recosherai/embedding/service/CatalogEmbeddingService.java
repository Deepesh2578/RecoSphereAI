package com.recosherai.embedding.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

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

/**
 * Controlled, explicit embedding workflow. Nothing here runs at application
 * startup; callers invoke {@link #run(int, boolean, boolean)} from the
 * local-only admin endpoint.
 *
 * <p>Safety properties:</p>
 * <ul>
 *   <li>Unchanged content is skipped using the SHA-256 input hash.</li>
 *   <li>One row per item/model/version; successful writes are upserts.</li>
 *   <li>A failed generation never overwrites an existing READY vector.</li>
 *   <li>Batches are bounded by configuration and the provider limit.</li>
 *   <li>No indefinite retries; retry count is explicitly configured.</li>
 * </ul>
 */
@Service
public class CatalogEmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(CatalogEmbeddingService.class);
    public static final int MAX_RUN_LIMIT = 100;

    private final CatalogEmbeddingCandidateReader candidateReader;
    private final CatalogEmbeddingRepository embeddings;
    private final EmbeddingProvider provider;
    private final EmbeddingInputBuilder inputBuilder;
    private final EmbeddingProperties properties;

    public CatalogEmbeddingService(
            CatalogEmbeddingCandidateReader candidateReader,
            CatalogEmbeddingRepository embeddings,
            EmbeddingProvider provider,
            EmbeddingInputBuilder inputBuilder,
            EmbeddingProperties properties) {
        this.candidateReader = candidateReader;
        this.embeddings = embeddings;
        this.provider = provider;
        this.inputBuilder = inputBuilder;
        this.properties = properties;
    }

    public EmbeddingRunResult run(int limit, boolean includeInactive, boolean force) {
        if (limit < 1 || limit > MAX_RUN_LIMIT) {
            throw new IllegalArgumentException(
                    "limit must be between 1 and " + MAX_RUN_LIMIT);
        }

        long startedAt = System.nanoTime();
        EmbeddingModelDescriptor descriptor = provider.descriptor();
        List<CatalogEmbeddingCandidate> candidates = candidateReader.load(
                descriptor.model(),
                descriptor.modelVersion(),
                limit,
                includeInactive);

        List<PlannedEmbedding> planned = new ArrayList<>();
        int skipped = 0;
        for (CatalogEmbeddingCandidate candidate : candidates) {
            EmbeddingInput input = inputBuilder.build(candidate);
            if (!force && hasCurrentEmbedding(candidate.id(), descriptor, input.contentHash())) {
                skipped++;
                continue;
            }
            planned.add(new PlannedEmbedding(candidate, input));
        }

        int embedded = 0;
        int failed = 0;
        int batchSize = Math.min(properties.batchSize(), descriptor.maxBatchInputs());

        for (int start = 0; start < planned.size(); start += batchSize) {
            List<PlannedEmbedding> batch = planned.subList(
                    start, Math.min(start + batchSize, planned.size()));
            List<String> texts = batch.stream()
                    .map(item -> item.input().text())
                    .toList();

            List<float[]> vectors;
            try {
                vectors = embedWithRetries(texts);
            } catch (RuntimeException exception) {
                String reason = failureReason(exception);
                log.warn("Embedding batch failed for {} item(s) ({})",
                        batch.size(), exception.getClass().getSimpleName());
                for (PlannedEmbedding item : batch) {
                    recordFailure(item.candidate().id(), descriptor, reason);
                    failed++;
                }
                continue;
            }

            for (int index = 0; index < batch.size(); index++) {
                PlannedEmbedding item = batch.get(index);
                try {
                    embeddings.upsertReady(
                            item.candidate().id(),
                            descriptor.model(),
                            descriptor.modelVersion(),
                            descriptor.dimensions(),
                            item.input().contentHash(),
                            vectors.get(index));
                    embedded++;
                } catch (RuntimeException exception) {
                    String reason = "Failed to persist embedding: " + failureReason(exception);
                    log.error("Failed to persist embedding for catalog item {} ({})",
                            item.candidate().id(), exception.getClass().getSimpleName());
                    recordFailure(item.candidate().id(), descriptor, reason);
                    failed++;
                }
            }
        }

        long durationMs = (System.nanoTime() - startedAt) / 1_000_000;
        EmbeddingRunResult result = new EmbeddingRunResult(
                descriptor.model(),
                descriptor.modelVersion(),
                descriptor.dimensions(),
                candidates.size(),
                embedded,
                skipped,
                failed,
                durationMs);
        log.info("Embedding run complete: candidates={}, embedded={}, skipped={}, failed={}, durationMs={}",
                result.candidates(), result.embedded(), result.skipped(),
                result.failed(), result.durationMs());
        return result;
    }

    public EmbeddingStatusSummary summary() {
        EmbeddingModelDescriptor descriptor = provider.descriptor();
        long ready = embeddings.countByStatus(
                descriptor.model(), descriptor.modelVersion(), EmbeddingStatus.READY);
        long failed = embeddings.countByStatus(
                descriptor.model(), descriptor.modelVersion(), EmbeddingStatus.FAILED);
        long total = embeddings.countCatalogItems(false);
        long active = embeddings.countCatalogItems(true);
        return new EmbeddingStatusSummary(
                descriptor.model(),
                descriptor.modelVersion(),
                descriptor.dimensions(),
                total,
                active,
                ready,
                failed,
                Math.max(0, total - ready - failed));
    }

    public StoredEmbedding metadata(UUID catalogItemId) {
        EmbeddingModelDescriptor descriptor = provider.descriptor();
        return embeddings.find(
                        catalogItemId, descriptor.model(), descriptor.modelVersion())
                .orElseThrow(() -> new EmbeddingNotFoundException(
                        "No embedding exists for catalog item " + catalogItemId
                                + " and model " + descriptor.modelTag()));
    }

    private boolean hasCurrentEmbedding(
            UUID catalogItemId, EmbeddingModelDescriptor descriptor, String contentHash) {
        return embeddings.find(
                        catalogItemId, descriptor.model(), descriptor.modelVersion())
                .filter(StoredEmbedding::isReady)
                .filter(stored -> stored.dimensions() == descriptor.dimensions())
                .filter(stored -> contentHash.equals(stored.contentHash()))
                .isPresent();
    }

    private List<float[]> embedWithRetries(List<String> texts) {
        int attempts = properties.retryAttempts() + 1;
        EmbeddingProviderException lastFailure = null;

        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return provider.embedBatch(texts);
            } catch (EmbeddingProviderException exception) {
                lastFailure = exception;
                if (attempt < attempts) {
                    log.warn("Embedding attempt {}/{} failed; retrying",
                            attempt, attempts);
                }
            }
        }
        throw lastFailure;
    }

    private void recordFailure(
            UUID catalogItemId, EmbeddingModelDescriptor descriptor, String reason) {
        try {
            embeddings.recordFailure(
                    catalogItemId,
                    descriptor.model(),
                    descriptor.modelVersion(),
                    descriptor.dimensions(),
                    reason);
        } catch (RuntimeException exception) {
            log.error("Failed to record embedding failure for catalog item {} ({})",
                    catalogItemId, exception.getClass().getSimpleName());
        }
    }

    private static String failureReason(RuntimeException exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return exception.getClass().getSimpleName();
        }
        return message.length() <= 500 ? message : message.substring(0, 500);
    }

    private record PlannedEmbedding(
            CatalogEmbeddingCandidate candidate, EmbeddingInput input) {
    }
}

package com.recosherai.embedding.api;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.service.CatalogEmbeddingService;

import jakarta.validation.Valid;

/**
 * Embedding administration.
 *
 * <p>These endpoints require an authenticated ADMIN session (Phase 7) and are
 * also protected by method security as defense in depth. The run endpoint is
 * deliberately bounded and is never invoked automatically at startup.
 */
@RestController
@RequestMapping("/api/v1/admin/embeddings")
@PreAuthorize("hasRole('ADMIN')")
public class AdminEmbeddingController {

    private final CatalogEmbeddingService embeddingService;
    private final EmbeddingProperties properties;

    public AdminEmbeddingController(
            CatalogEmbeddingService embeddingService, EmbeddingProperties properties) {
        this.embeddingService = embeddingService;
        this.properties = properties;
    }

    @PostMapping("/run")
    public EmbeddingRunResponse run(
            @Valid @RequestBody(required = false) EmbeddingRunRequest request) {
        int defaultLimit = Math.min(
                CatalogEmbeddingService.MAX_RUN_LIMIT, properties.defaultRunLimit());
        int limit = request == null || request.limit() == null
                ? defaultLimit
                : request.limit();
        boolean includeInactive = request != null
                && Boolean.TRUE.equals(request.includeInactive());
        boolean force = request != null && Boolean.TRUE.equals(request.force());

        return EmbeddingRunResponse.from(embeddingService.run(limit, includeInactive, force));
    }

    @GetMapping("/status")
    public EmbeddingStatusResponse status() {
        return EmbeddingStatusResponse.from(embeddingService.summary());
    }

    @GetMapping("/{itemId}")
    public EmbeddingMetadataResponse metadata(@PathVariable UUID itemId) {
        return EmbeddingMetadataResponse.from(embeddingService.metadata(itemId));
    }
}

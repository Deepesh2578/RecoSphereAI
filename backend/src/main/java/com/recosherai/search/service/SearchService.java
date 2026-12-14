package com.recosherai.search.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.catalog.api.CatalogItemSummary;
import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.embedding.provider.EmbeddingProviderException;
import com.recosherai.search.api.SearchResponse;
import com.recosherai.search.api.SearchResultItem;
import com.recosherai.search.api.SearchSignals;
import com.recosherai.search.config.SearchProperties;
import com.recosherai.search.domain.FusedCandidate;
import com.recosherai.search.domain.ReciprocalRankFusion;
import com.recosherai.search.domain.SearchCandidate;
import com.recosherai.search.domain.SearchMode;
import com.recosherai.search.persistence.LexicalSearchRepository;
import com.recosherai.search.persistence.SemanticSearchRepository;

/**
 * Hybrid catalog search.
 *
 * <p>Semantic and lexical retrieval are executed independently. Each applies
 * the same active/category filters, then reciprocal rank fusion deduplicates
 * and ranks the combined candidate set. Query embedding is a single provider
 * call per request; search never writes or refreshes stored embeddings.</p>
 */
@Service
@Transactional(readOnly = true)
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final SemanticSearchRepository semanticRepository;
    private final LexicalSearchRepository lexicalRepository;
    private final CatalogItemRepository catalogItems;
    private final EmbeddingProvider embeddingProvider;
    private final EmbeddingProperties embeddingProperties;
    private final SearchProperties searchProperties;

    public SearchService(
            SemanticSearchRepository semanticRepository,
            LexicalSearchRepository lexicalRepository,
            CatalogItemRepository catalogItems,
            EmbeddingProvider embeddingProvider,
            EmbeddingProperties embeddingProperties,
            SearchProperties searchProperties) {
        this.semanticRepository = semanticRepository;
        this.lexicalRepository = lexicalRepository;
        this.catalogItems = catalogItems;
        this.embeddingProvider = embeddingProvider;
        this.embeddingProperties = embeddingProperties;
        this.searchProperties = searchProperties;
    }

    public SearchResponse search(
            String rawQuery,
            String rawMode,
            String rawCategory,
            Boolean active,
            int page,
            int size) {
        String query = normalizeQuery(rawQuery);
        SearchMode mode = SearchMode.parse(rawMode);
        String category = normalizeCategory(rawCategory);
        boolean activeOnly = active == null || active;
        validatePaging(page, size);

        List<SearchCandidate> semantic = List.of();
        List<SearchCandidate> lexical = List.of();
        SearchUnavailableException semanticFailure = null;
        SearchUnavailableException lexicalFailure = null;

        if (mode.includesSemantic()) {
            try {
                semantic = semanticCandidates(query, category, activeOnly);
            } catch (SearchUnavailableException exception) {
                semanticFailure = exception;
            } catch (DataAccessException exception) {
                semanticFailure = new SearchUnavailableException(
                        "Semantic retrieval failed", exception);
            }
        }

        if (mode.includesLexical()) {
            try {
                lexical = lexicalCandidates(query, category, activeOnly);
            } catch (DataAccessException exception) {
                lexicalFailure = new SearchUnavailableException(
                        "Lexical retrieval failed", exception);
            }
        }

        boolean degraded = false;
        String notice = null;

        if (mode == SearchMode.SEMANTIC && semanticFailure != null) {
            log.warn("Semantic search unavailable ({})",
                    semanticFailure.getClass().getSimpleName());
            throw new SearchUnavailableException(
                    "Semantic search is temporarily unavailable", semanticFailure);
        }
        if (mode == SearchMode.LEXICAL && lexicalFailure != null) {
            log.warn("Lexical search unavailable ({})",
                    lexicalFailure.getClass().getSimpleName());
            throw new SearchUnavailableException(
                    "Lexical search is temporarily unavailable", lexicalFailure);
        }

        if (mode == SearchMode.HYBRID && (semanticFailure != null || lexicalFailure != null)) {
            if (semanticFailure != null && lexicalFailure != null) {
                log.error("Both search retrievers failed ({}, {})",
                        semanticFailure.getClass().getSimpleName(),
                        lexicalFailure.getClass().getSimpleName());
                throw new SearchUnavailableException(
                        "Search is temporarily unavailable", semanticFailure);
            }

            degraded = true;
            if (semanticFailure != null) {
                log.warn("Semantic retrieval failed; serving lexical results ({})",
                        semanticFailure.getClass().getSimpleName());
                notice = "Semantic ranking is temporarily unavailable; "
                        + "showing lexical results only.";
            } else {
                log.warn("Lexical retrieval failed; serving semantic results ({})",
                        lexicalFailure.getClass().getSimpleName());
                notice = "Lexical ranking is temporarily unavailable; "
                        + "showing semantic results only.";
            }
        }

        List<FusedCandidate> fused = ReciprocalRankFusion.fuse(
                semantic, lexical, searchProperties.fusionConstant());

        long totalElements = fused.size();
        int fromIndex = (int) Math.min((long) page * size, totalElements);
        int toIndex = Math.min(fromIndex + size, fused.size());
        List<FusedCandidate> pageCandidates = fused.subList(fromIndex, toIndex);

        Map<UUID, CatalogItem> itemsById = loadItems(pageCandidates);
        List<SearchResultItem> content = new ArrayList<>(pageCandidates.size());
        for (FusedCandidate candidate : pageCandidates) {
            CatalogItem item = itemsById.get(candidate.id());
            if (item == null) {
                continue;
            }
            content.add(new SearchResultItem(
                    CatalogItemSummary.from(item),
                    content.size() + fromIndex + 1,
                    mode.wireName(),
                    new SearchSignals(
                            candidate.matchedSemantically(),
                            candidate.matchedLexically(),
                            candidate.semanticRank(),
                            candidate.lexicalRank(),
                            rounded(candidate.semanticScore()),
                            rounded(candidate.lexicalScore())),
                    explain(candidate)));
        }

        int totalPages = totalElements == 0
                ? 0
                : (int) Math.ceil(totalElements / (double) size);

        return new SearchResponse(
                query,
                mode.wireName(),
                degraded,
                notice,
                List.copyOf(content),
                page,
                size,
                totalElements,
                totalPages);
    }

    private List<SearchCandidate> semanticCandidates(
            String query, String category, boolean activeOnly) {
        verifyProviderIdentity();

        float[] vector;
        try {
            vector = embeddingProvider.embed(query);
        } catch (EmbeddingProviderException exception) {
            throw new SearchUnavailableException("Query embedding failed", exception);
        } catch (IllegalArgumentException exception) {
            throw new SearchUnavailableException("Query embedding was rejected", exception);
        }

        validateQueryVector(vector);
        return semanticRepository.search(
                vector,
                embeddingProperties.model(),
                embeddingProperties.modelVersion(),
                embeddingProperties.dimensions(),
                activeOnly,
                category,
                searchProperties.candidateLimit());
    }

    private List<SearchCandidate> lexicalCandidates(
            String query, String category, boolean activeOnly) {
        return lexicalRepository.search(
                query,
                activeOnly,
                category,
                searchProperties.candidateLimit());
    }

    /**
     * Query vectors are only comparable when the provider identity matches the
     * stored embedding identity. A mismatch is a configuration error, not an
     * empty result.
     */
    private void verifyProviderIdentity() {
        EmbeddingModelDescriptor descriptor = embeddingProvider.descriptor();
        boolean matches = descriptor != null
                && embeddingProperties.model().equals(descriptor.model())
                && embeddingProperties.modelVersion().equals(descriptor.modelVersion())
                && embeddingProperties.dimensions() == descriptor.dimensions();

        if (!matches) {
            throw new SearchUnavailableException(
                    "Embedding provider identity does not match the configured "
                            + "embedding model and version");
        }
    }

    private void validateQueryVector(float[] vector) {
        if (vector == null || vector.length != embeddingProperties.dimensions()) {
            throw new SearchUnavailableException(
                    "Query embedding has an unexpected dimension");
        }

        double squaredNorm = 0.0;
        for (float component : vector) {
            if (!Float.isFinite(component)) {
                throw new SearchUnavailableException(
                        "Query embedding contains a non-finite value");
            }
            squaredNorm += (double) component * component;
        }
        if (squaredNorm == 0.0) {
            throw new SearchUnavailableException("Query embedding is a zero vector");
        }
    }

    private Map<UUID, CatalogItem> loadItems(List<FusedCandidate> candidates) {
        if (candidates.isEmpty()) {
            return Map.of();
        }

        List<UUID> ids = candidates.stream().map(FusedCandidate::id).toList();
        Map<UUID, CatalogItem> items = new LinkedHashMap<>();
        for (CatalogItem item : catalogItems.findAllWithDetailsByIdIn(ids)) {
            items.put(item.getId(), item);
        }
        return items;
    }

    private void validatePaging(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be greater than or equal to 0");
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be at least 1");
        }
        if (size > searchProperties.maxPageSize()) {
            throw new IllegalArgumentException(
                    "size must be at most " + searchProperties.maxPageSize());
        }
    }

    private String normalizeQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            throw new IllegalArgumentException("q must not be blank");
        }

        String query = WHITESPACE.matcher(rawQuery).replaceAll(" ").trim();
        if (query.length() > searchProperties.maxQueryLength()) {
            throw new IllegalArgumentException(
                    "q must be at most " + searchProperties.maxQueryLength()
                            + " characters");
        }
        return query;
    }

    private static String normalizeCategory(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            return null;
        }
        return rawCategory.trim().toLowerCase(Locale.ROOT);
    }

    private static Double rounded(Double value) {
        if (value == null) {
            return null;
        }
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }

    private static String explain(FusedCandidate candidate) {
        if (candidate.matchedSemantically() && candidate.matchedLexically()) {
            return "Matched by both semantic similarity (semantic rank "
                    + candidate.semanticRank() + ") and lexical terms (lexical rank "
                    + candidate.lexicalRank() + ").";
        }
        if (candidate.matchedSemantically()) {
            return "Matched by semantic similarity (semantic rank "
                    + candidate.semanticRank() + "); no lexical term match.";
        }
        return "Matched by lexical terms (lexical rank "
                + candidate.lexicalRank() + "); no semantic match.";
    }
}

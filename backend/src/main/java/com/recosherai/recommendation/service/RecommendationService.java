package com.recosherai.recommendation.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.catalog.api.CatalogItemSummary;
import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.domain.Category;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.repository.CategoryRepository;
import com.recosherai.catalog.service.CatalogNotFoundException;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.embedding.provider.EmbeddingModelDescriptor;
import com.recosherai.embedding.provider.EmbeddingProvider;
import com.recosherai.embedding.provider.EmbeddingProviderException;
import com.recosherai.recommendation.api.RecommendationApplied;
import com.recosherai.recommendation.api.RecommendationItem;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.api.RecommendationSignals;
import com.recosherai.recommendation.config.RecommendationProperties;
import com.recosherai.recommendation.domain.CandidateRow;
import com.recosherai.recommendation.domain.CandidateSource;
import com.recosherai.recommendation.domain.DiscoveryOrdering;
import com.recosherai.recommendation.domain.MmrReranker;
import com.recosherai.recommendation.domain.RecommendationCandidate;
import com.recosherai.recommendation.domain.RecommendationScorer;
import com.recosherai.recommendation.domain.ScoringOutcome;
import com.recosherai.recommendation.persistence.CandidateQuery;
import com.recosherai.recommendation.persistence.RecommendationCandidateRepository;

/**
 * Content-based recommendations with explicit, inspectable evidence.
 *
 * <p>Three strategies share one bounded pipeline:</p>
 * <ul>
 *   <li>{@code similar}: item-to-item cosine similarity from stored vectors</li>
 *   <li>{@code preferences}: positive-item, text, and category preferences</li>
 *   <li>{@code discovery}: deterministic category-balanced catalog ordering</li>
 * </ul>
 *
 * <p>Search indexes are not reused because this phase ranks items against
 * item or preference vectors rather than a query string. Text preferences are
 * embedded once per request; similar-item and discovery paths make no Ollama
 * calls. No vectors are generated on startup and no results are persisted.</p>
 */
@Service
@Transactional(readOnly = true)
public class RecommendationService {

    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final String DISCOVERY_NOTICE =
            "Discovery results are based on catalog categories and release years, "
                    + "not on personal preferences.";
    private static final String NO_EVIDENCE_NOTICE =
            "No active catalog item met the configured relevance threshold "
                    + "for the declared preferences.";

    private final RecommendationCandidateRepository candidates;
    private final CatalogItemRepository catalogItems;
    private final CategoryRepository categories;
    private final EmbeddingProvider embeddingProvider;
    private final EmbeddingProperties embeddingProperties;
    private final RecommendationProperties properties;

    public RecommendationService(
            RecommendationCandidateRepository candidates,
            CatalogItemRepository catalogItems,
            CategoryRepository categories,
            EmbeddingProvider embeddingProvider,
            EmbeddingProperties embeddingProperties,
            RecommendationProperties properties) {
        this.candidates = candidates;
        this.catalogItems = catalogItems;
        this.categories = categories;
        this.embeddingProvider = embeddingProvider;
        this.embeddingProperties = embeddingProperties;
        this.properties = properties;
    }

    public RecommendationResponse similar(
            UUID sourceItemId,
            String rawCategory,
            Integer rawLimit,
            Boolean rawDiversity) {
        CatalogItem source = catalogItems.findById(sourceItemId)
                .orElseThrow(() -> CatalogNotFoundException.item(sourceItemId));
        String category = normalizeCategory(rawCategory);
        validateCategory(category);
        int limit = resolveLimit(rawLimit);
        boolean diversity = resolveDiversity(rawDiversity);
        RecommendationApplied applied = new RecommendationApplied(
                sourceItemId, List.of(), List.of(sourceItemId), List.of(),
                null, category, diversity, 0);

        float[] sourceVector;
        try {
            sourceVector = candidates.findVector(
                    sourceItemId,
                    embeddingProperties.model(),
                    embeddingProperties.modelVersion(),
                    embeddingProperties.dimensions()).orElse(null);
        } catch (DataAccessException exception) {
            throw new RecommendationUnavailableException(
                    "Recommendation retrieval is temporarily unavailable", exception);
        }

        if (sourceVector == null) {
            return empty(
                    "similar", false, false,
                    "The selected item has no compatible READY embedding. "
                            + "Run the embedding workflow before requesting similar items.",
                    applied, limit);
        }

        List<CandidateRow> rows;
        try {
            rows = candidates.findCandidates(new CandidateQuery(
                    List.of(sourceItemId),
                    List.of(),
                    List.of(sourceItemId),
                    List.of(),
                    false,
                    null,
                    true,
                    category,
                    properties.candidateLimit(),
                    embeddingProperties.model(),
                    embeddingProperties.modelVersion(),
                    embeddingProperties.dimensions()));
        } catch (DataAccessException exception) {
            throw new RecommendationUnavailableException(
                    "Recommendation retrieval is temporarily unavailable", exception);
        }

        ScoringOutcome outcome = RecommendationScorer.score(rows, properties, Set.of());
        if (outcome.candidates().isEmpty()) {
            return empty(
                    "similar", false, false,
                    "No active item with a compatible embedding met the configured "
                            + "similarity threshold.",
                    applied, limit);
        }

        return rankedResponse(
                "similar", false, false, null, applied,
                outcome.candidates(), limit, diversity, source.getTitle(), Map.of());
    }

    public RecommendationResponse recommend(RecommendationRequest request) {
        return recommend(request, List.of());
    }

    /**
     * Recommendation flow with additional exclusions. The personalized API uses
     * this to keep items the user already liked, disliked, or saved out of the
     * result list without turning them into negative evidence.
     */
    public RecommendationResponse recommend(
            RecommendationRequest request, Collection<UUID> extraExcludedIds) {
        if (request == null) {
            return discovery(null, null, null, false, emptyApplied(null, false));
        }

        List<UUID> extraExcluded = extraExcludedIds == null
                ? List.of()
                : extraExcludedIds.stream().filter(Objects::nonNull).distinct().toList();

        List<UUID> positive = uniqueIds(request.positiveItemIds(), "positiveItemIds");
        List<UUID> negative = uniqueIds(request.negativeItemIds(), "negativeItemIds");
        validatePreferenceCounts(positive, negative);

        List<String> categoryPreferences =
                normalizeCategories(request.categoryPreferences());
        String category = normalizeCategory(request.category());
        validateCategory(category);
        String textPreference = normalizeText(request.textPreference());
        int limit = resolveLimit(request.limit());
        boolean diversity = resolveDiversity(request.diversity());

        if (!positive.isEmpty() && !negative.isEmpty()
                && positive.stream().anyMatch(negative::contains)) {
            throw new IllegalArgumentException(
                    "An item cannot be both a positive and a negative preference");
        }

        Map<UUID, CatalogItem> positiveItems = loadItems(positive, "positive");
        Map<UUID, CatalogItem> negativeItems = loadItems(negative, "negative");
        Map<UUID, String> positiveTitles = titles(positiveItems);

        RecommendationApplied applied = new RecommendationApplied(
                null,
                List.copyOf(categoryPreferences),
                List.copyOf(positive),
                List.copyOf(negative),
                textPreference,
                category,
                diversity,
                0);

        boolean noPreferences = positive.isEmpty()
                && negative.isEmpty()
                && categoryPreferences.isEmpty()
                && textPreference == null;
        if (noPreferences) {
            return discovery(category, limit, diversity, false, applied, DISCOVERY_NOTICE, extraExcluded);
        }

        Set<UUID> usablePositive = usablePositiveIds(positive);
        boolean noUsableSemanticPreference = usablePositive.isEmpty()
                && textPreference == null
                && categoryPreferences.isEmpty();

        if (noUsableSemanticPreference && !positive.isEmpty()) {
            return discovery(
                    category, limit, diversity, true, applied,
                    "The selected positive items have no compatible READY embeddings. "
                            + "Showing deterministic discovery results instead.",
                    extraExcluded);
        }

        if (usablePositive.isEmpty() && textPreference == null
                && categoryPreferences.isEmpty() && !negative.isEmpty()) {
            return discovery(
                    category, limit, diversity, true, applied,
                    "No positive preference was supplied. Showing deterministic "
                            + "discovery results with negative preferences excluded.",
                    extraExcluded);
        }

        boolean categoryOnly = usablePositive.isEmpty()
                && textPreference == null
                && !categoryPreferences.isEmpty();
        if (categoryOnly) {
            List<UUID> categoryExcluded = new ArrayList<>(negative);
            categoryExcluded.addAll(extraExcluded);
            List<CandidateRow> rows = findCandidates(
                    List.of(),
                    negative,
                    categoryExcluded,
                    categoryPreferences,
                    true,
                    null,
                    category);
            ScoringOutcome outcome = RecommendationScorer.score(
                    rows, properties, Set.copyOf(categoryPreferences));
            if (outcome.candidates().isEmpty()) {
                return empty(
                        "preferences", true, false,
                        "No active item with a compatible embedding matches the "
                                + "preferred categories.",
                        applied, limit);
            }
            return rankedResponse(
                    "preferences", true, false,
                    outcome.suppressedByNegativeFeedback() > 0
                            ? "Some candidates were suppressed because they were too "
                                    + "similar to negative preferences."
                            : null,
                    withSuppressed(applied, outcome.suppressedByNegativeFeedback()),
                    byRecency(outcome.candidates()), limit, diversity, null, positiveTitles);
        }

        float[] textVector = textPreference == null ? null : embedText(textPreference);
        List<UUID> excluded = new ArrayList<>(positive);
        excluded.addAll(negative);
        excluded.addAll(extraExcluded);
        List<CandidateRow> rows = findCandidates(
                positive,
                negative,
                excluded,
                categoryPreferences,
                false,
                textVector,
                category);
        ScoringOutcome outcome = RecommendationScorer.score(
                rows, properties, Set.copyOf(categoryPreferences));

        if (outcome.candidates().isEmpty()) {
            return empty(
                    "preferences", true, false,
                    NO_EVIDENCE_NOTICE,
                    withSuppressed(applied, outcome.suppressedByNegativeFeedback()),
                    limit);
        }

        String notice = outcome.suppressedByNegativeFeedback() > 0
                ? "Some candidates were suppressed because they were too similar "
                        + "to negative preferences."
                : null;

        return rankedResponse(
                "preferences", true, false, notice,
                withSuppressed(applied, outcome.suppressedByNegativeFeedback()),
                outcome.candidates(), limit, diversity, null, positiveTitles);
    }

    public RecommendationResponse discovery(
            String rawCategory,
            Integer rawLimit,
            Boolean rawDiversity,
            boolean fallback,
            RecommendationApplied applied) {
        return discovery(
                rawCategory,
                rawLimit,
                rawDiversity,
                fallback,
                applied,
                fallback
                        ? "No usable personalization signals were available. "
                                + "Showing deterministic discovery results instead."
                        : DISCOVERY_NOTICE,
                List.of());
    }

    private RecommendationResponse discovery(
            String rawCategory,
            Integer rawLimit,
            Boolean rawDiversity,
            boolean fallback,
            RecommendationApplied applied,
            String notice,
            Collection<UUID> extraExcludedIds) {
        String category = normalizeCategory(rawCategory);
        validateCategory(category);
        int limit = resolveLimit(rawLimit);

        List<CandidateRow> rows;
        try {
            rows = candidates.findDiscoveryCandidates(
                    embeddingProperties.model(),
                    embeddingProperties.modelVersion(),
                    embeddingProperties.dimensions(),
                    true,
                    category,
                    properties.candidateLimit());
        } catch (DataAccessException exception) {
            throw new RecommendationUnavailableException(
                    "Recommendation retrieval is temporarily unavailable", exception);
        }

        List<CandidateRow> ordered = DiscoveryOrdering.roundRobin(rows);
        Set<UUID> excluded = new LinkedHashSet<>(applied.negativeItemIds());
        if (extraExcludedIds != null) {
            excluded.addAll(extraExcludedIds);
        }
        if (!excluded.isEmpty()) {
            ordered = ordered.stream()
                    .filter(row -> !excluded.contains(row.id()))
                    .toList();
        }
        List<CandidateRow> page = ordered.subList(0, Math.min(limit, ordered.size()));
        Map<UUID, CatalogItem> items = loadItems(
                page.stream().map(CandidateRow::id).toList(), null);
        Map<String, String> categoryNames = categoryNames();

        Map<String, Integer> perCategoryIndex = new LinkedHashMap<>();
        List<RecommendationItem> content = new ArrayList<>(page.size());
        for (CandidateRow row : page) {
            CatalogItem item = items.get(row.id());
            if (item == null) {
                continue;
            }
            int categoryIndex = perCategoryIndex.merge(
                    row.categorySlug(), 1, Integer::sum) - 1;
            content.add(new RecommendationItem(
                    CatalogItemSummary.from(item),
                    content.size() + 1,
                    null,
                    new RecommendationSignals(
                            null, null, null, false,
                            List.of(CandidateSource.DISCOVERY.name().toLowerCase(Locale.ROOT)),
                            false, true),
                    List.of(discoveryReason(row, categoryIndex, categoryNames))));
        }

        RecommendationApplied discoveryApplied = new RecommendationApplied(
                applied.sourceItemId(),
                applied.categoryPreferences(),
                applied.positiveItemIds(),
                applied.negativeItemIds(),
                applied.textPreference(),
                category,
                false,
                0);

        return new RecommendationResponse(
                "discovery",
                false,
                fallback,
                notice,
                discoveryApplied,
                List.copyOf(content),
                limit,
                ordered.size(),
                false,
                "none");
    }

    private RecommendationResponse rankedResponse(
            String strategy,
            boolean personalized,
            boolean fallback,
            String notice,
            RecommendationApplied applied,
            List<RecommendationCandidate> scored,
            int limit,
            boolean diversity,
            String sourceTitle,
            Map<UUID, String> positiveTitles) {
        boolean diversityApplied = diversity && scored.size() > 1;
        List<RecommendationCandidate> ordered = scored;
        if (diversityApplied) {
            Map<UUID, float[]> vectors = findVectors(scored);
            if (!vectors.isEmpty()) {
                ordered = MmrReranker.rerank(scored, vectors, properties.mmrLambda());
            } else {
                diversityApplied = false;
            }
        }

        List<RecommendationCandidate> page =
                ordered.subList(0, Math.min(limit, ordered.size()));
        Map<UUID, CatalogItem> items = loadItems(
                page.stream().map(RecommendationCandidate::id).toList(), null);
        Map<String, String> categoryNames = categoryNames();

        List<RecommendationItem> content = new ArrayList<>(page.size());
        for (RecommendationCandidate candidate : page) {
            CatalogItem item = items.get(candidate.id());
            if (item == null) {
                continue;
            }
            content.add(new RecommendationItem(
                    CatalogItemSummary.from(item),
                    content.size() + 1,
                    rounded(candidate.score()),
                    new RecommendationSignals(
                            rounded(candidate.positiveSimilarity()),
                            rounded(candidate.textSimilarity()),
                            rounded(candidate.negativeSimilarity()),
                            candidate.categoryMatch(),
                            candidate.sources().stream()
                                    .map(source -> source.name().toLowerCase(Locale.ROOT))
                                    .sorted()
                                    .toList(),
                            candidate.negativePenalty() > 0.0,
                            false,
                            rounded(candidate.score()),
                            null,
                            0,
                            false),
                    reasons(candidate, sourceTitle, positiveTitles, categoryNames)));
        }

        return new RecommendationResponse(
                strategy,
                personalized,
                fallback,
                notice,
                applied,
                List.copyOf(content),
                limit,
                ordered.size(),
                diversityApplied,
                diversityApplied ? "mmr" : "none");
    }

    private RecommendationResponse empty(
            String strategy,
            boolean personalized,
            boolean fallback,
            String notice,
            RecommendationApplied applied,
            int limit) {
        return new RecommendationResponse(
                strategy,
                personalized,
                fallback,
                notice,
                applied,
                List.of(),
                limit,
                0,
                false,
                "none");
    }

    private List<CandidateRow> findCandidates(
            List<UUID> positive,
            List<UUID> negative,
            List<UUID> exclude,
            List<String> preferredCategories,
            boolean restrictToPreferredCategories,
            float[] textVector,
            String resultCategory) {
        try {
            return candidates.findCandidates(new CandidateQuery(
                    positive,
                    negative,
                    exclude,
                    preferredCategories,
                    restrictToPreferredCategories,
                    textVector,
                    true,
                    resultCategory,
                    properties.candidateLimit(),
                    embeddingProperties.model(),
                    embeddingProperties.modelVersion(),
                    embeddingProperties.dimensions()));
        } catch (DataAccessException exception) {
            throw new RecommendationUnavailableException(
                    "Recommendation retrieval is temporarily unavailable", exception);
        }
    }

    private Set<UUID> usablePositiveIds(List<UUID> positive) {
        if (positive.isEmpty()) {
            return Set.of();
        }
        try {
            return candidates.findVectors(
                    positive,
                    embeddingProperties.model(),
                    embeddingProperties.modelVersion(),
                    embeddingProperties.dimensions()).keySet();
        } catch (DataAccessException exception) {
            throw new RecommendationUnavailableException(
                    "Recommendation retrieval is temporarily unavailable", exception);
        }
    }

    private Map<UUID, float[]> findVectors(List<RecommendationCandidate> scored) {
        try {
            return candidates.findVectors(
                    scored.stream().map(RecommendationCandidate::id).toList(),
                    embeddingProperties.model(),
                    embeddingProperties.modelVersion(),
                    embeddingProperties.dimensions());
        } catch (DataAccessException exception) {
            throw new RecommendationUnavailableException(
                    "Recommendation retrieval is temporarily unavailable", exception);
        }
    }

    private float[] embedText(String textPreference) {
        verifyProviderIdentity();
        float[] vector;
        try {
            vector = embeddingProvider.embed(textPreference);
        } catch (EmbeddingProviderException exception) {
            throw new RecommendationUnavailableException(
                    "Text preference embedding failed", exception);
        } catch (IllegalArgumentException exception) {
            throw new RecommendationUnavailableException(
                    "Text preference embedding was rejected", exception);
        }
        validateVector(vector);
        return vector;
    }

    private void verifyProviderIdentity() {
        EmbeddingModelDescriptor descriptor = embeddingProvider.descriptor();
        boolean matches = descriptor != null
                && embeddingProperties.model().equals(descriptor.model())
                && embeddingProperties.modelVersion().equals(descriptor.modelVersion())
                && embeddingProperties.dimensions() == descriptor.dimensions();
        if (!matches) {
            throw new RecommendationUnavailableException(
                    "Embedding provider identity does not match the configured "
                            + "embedding model and version");
        }
    }

    private void validateVector(float[] vector) {
        if (vector == null || vector.length != embeddingProperties.dimensions()) {
            throw new RecommendationUnavailableException(
                    "Text preference embedding has an unexpected dimension");
        }
        double squaredNorm = 0.0;
        for (float component : vector) {
            if (!Float.isFinite(component)) {
                throw new RecommendationUnavailableException(
                        "Text preference embedding contains a non-finite value");
            }
            squaredNorm += (double) component * component;
        }
        if (squaredNorm == 0.0) {
            throw new RecommendationUnavailableException(
                    "Text preference embedding is a zero vector");
        }
    }

    private Map<UUID, CatalogItem> loadItems(Collection<UUID> ids, String role) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CatalogItem> items = new LinkedHashMap<>();
        for (CatalogItem item : catalogItems.findAllWithDetailsByIdIn(ids)) {
            items.put(item.getId(), item);
        }
        if (role != null && items.size() != new LinkedHashSet<>(ids).size()) {
            List<UUID> missing = ids.stream()
                    .filter(id -> !items.containsKey(id))
                    .distinct()
                    .toList();
            throw new IllegalArgumentException(
                    "Unknown " + role + " item id: " + missing.getFirst());
        }
        return items;
    }

    private static Map<UUID, String> titles(Map<UUID, CatalogItem> items) {
        Map<UUID, String> titles = new LinkedHashMap<>();
        items.forEach((id, item) -> titles.put(id, item.getTitle()));
        return Map.copyOf(titles);
    }

    private Map<String, String> categoryNames() {
        Map<String, String> names = new LinkedHashMap<>();
        for (Category category : categories.findAll()) {
            names.put(category.getSlug(), category.getName());
        }
        return Map.copyOf(names);
    }

    private void validateCategory(String slug) {
        if (slug == null) {
            return;
        }
        boolean known = categories.findAll().stream()
                .anyMatch(category -> category.getSlug().equals(slug));
        if (!known) {
            throw new IllegalArgumentException("Unknown category slug: " + slug);
        }
    }

    private List<String> normalizeCategories(List<String> rawCategories) {
        if (rawCategories == null || rawCategories.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String raw : rawCategories) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String slug = raw.trim().toLowerCase(Locale.ROOT);
            validateCategory(slug);
            normalized.add(slug);
        }
        return List.copyOf(normalized);
    }

    private String normalizeCategory(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            return null;
        }
        return rawCategory.trim().toLowerCase(Locale.ROOT);
    }

    private static List<UUID> uniqueIds(List<UUID> ids, String field) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<UUID> unique = new LinkedHashSet<>();
        for (UUID id : ids) {
            if (id == null) {
                throw new IllegalArgumentException(field + " must not contain null");
            }
            unique.add(id);
        }
        return List.copyOf(unique);
    }

    private void validatePreferenceCounts(List<UUID> positive, List<UUID> negative) {
        if (positive.size() > properties.maxPositiveItems()) {
            throw new IllegalArgumentException(
                    "positiveItemIds must contain at most "
                            + properties.maxPositiveItems() + " items");
        }
        if (negative.size() > properties.maxNegativeItems()) {
            throw new IllegalArgumentException(
                    "negativeItemIds must contain at most "
                            + properties.maxNegativeItems() + " items");
        }
    }

    private String normalizeText(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return null;
        }
        String text = WHITESPACE.matcher(rawText).replaceAll(" ").trim();
        if (text.length() > properties.maxTextLength()) {
            throw new IllegalArgumentException(
                    "textPreference must be at most "
                            + properties.maxTextLength() + " characters");
        }
        return text;
    }

    private int resolveLimit(Integer rawLimit) {
        int limit = rawLimit == null ? properties.defaultLimit() : rawLimit;
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1");
        }
        if (limit > properties.maxLimit()) {
            throw new IllegalArgumentException(
                    "limit must be at most " + properties.maxLimit());
        }
        return limit;
    }

    private boolean resolveDiversity(Boolean rawDiversity) {
        return rawDiversity == null ? properties.defaultDiversity() : rawDiversity;
    }

    private static List<RecommendationCandidate> byRecency(
            List<RecommendationCandidate> candidates) {
        return candidates.stream()
                .sorted(Comparator
                        .comparing(
                                RecommendationCandidate::releaseYear,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(RecommendationCandidate::title)
                        .thenComparing(RecommendationCandidate::id))
                .toList();
    }

    private static RecommendationApplied withSuppressed(
            RecommendationApplied applied, int suppressed) {
        return new RecommendationApplied(
                applied.sourceItemId(),
                applied.categoryPreferences(),
                applied.positiveItemIds(),
                applied.negativeItemIds(),
                applied.textPreference(),
                applied.category(),
                applied.diversity(),
                suppressed);
    }

    private static RecommendationApplied emptyApplied(String category, boolean diversity) {
        return new RecommendationApplied(
                null, List.of(), List.of(), List.of(), null, category, diversity, 0);
    }

    private static List<String> reasons(
            RecommendationCandidate candidate,
            String sourceTitle,
            Map<UUID, String> positiveTitles,
            Map<String, String> categoryNames) {
        List<String> reasons = new ArrayList<>();
        if (candidate.negativePenalty() > 0.0) {
            reasons.add("Down-ranked for similarity to a negative preference.");
        }
        if (candidate.sources().contains(CandidateSource.POSITIVE_ITEM)) {
            if (sourceTitle != null) {
                reasons.add("Similar to “" + sourceTitle + "” (cosine "
                        + format(candidate.positiveSimilarity()) + ").");
            } else {
                String title = positiveTitles.getOrDefault(
                        candidate.bestPositiveItemId(), "a selected item");
                reasons.add("Similar to selected item “" + title + "” (cosine "
                        + format(candidate.positiveSimilarity()) + ").");
            }
        }
        if (candidate.sources().contains(CandidateSource.TEXT_PREFERENCE)) {
            reasons.add("Relevant to the declared text preference (cosine "
                    + format(candidate.textSimilarity()) + ").");
        }
        if (candidate.sources().contains(CandidateSource.CATEGORY_PREFERENCE)) {
            reasons.add("Matches preferred category “"
                    + categoryNames.getOrDefault(candidate.categorySlug(),
                            candidate.categorySlug())
                    + "”.");
        }
        if (reasons.isEmpty()) {
            reasons.add("Recommended by the configured content signals.");
        }
        return List.copyOf(reasons);
    }

    private static String discoveryReason(
            CandidateRow row, int categoryIndex, Map<String, String> categoryNames) {
        String categoryName = categoryNames.getOrDefault(
                row.categorySlug(), row.categorySlug());
        String year = row.releaseYear() == null
                ? "release year unknown"
                : String.valueOf(row.releaseYear());
        if (categoryIndex == 0) {
            return "Catalog discovery: first item in category “" + categoryName
                    + "” by release year (" + year + ").";
        }
        return "Catalog discovery: category “" + categoryName + "” (" + year + ").";
    }

    private static String format(Double similarity) {
        if (similarity == null) {
            return "unknown";
        }
        return String.format(Locale.ROOT, "%.3f", similarity);
    }

    private static Double rounded(Double value) {
        if (value == null) {
            return null;
        }
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }

    private static double rounded(double value) {
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }
}

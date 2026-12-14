package com.recosherai.recommendation.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.catalog.api.CatalogItemSummary;
import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.embedding.config.EmbeddingProperties;
import com.recosherai.identity.persistence.FeedbackRepository;
import com.recosherai.identity.persistence.PositiveSeed;
import com.recosherai.recommendation.api.CollaborativeMetadata;
import com.recosherai.recommendation.api.RecommendationApplied;
import com.recosherai.recommendation.api.RecommendationItem;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.api.RecommendationSignals;
import com.recosherai.recommendation.config.CollaborativeProperties;
import com.recosherai.recommendation.config.HybridProperties;
import com.recosherai.recommendation.config.RecommendationProperties;
import com.recosherai.recommendation.domain.CandidateSource;
import com.recosherai.recommendation.domain.CollaborativeCandidate;
import com.recosherai.recommendation.domain.HybridCandidate;
import com.recosherai.recommendation.domain.HybridRanker;
import com.recosherai.recommendation.domain.ItemItemCollaborativeScorer;
import com.recosherai.recommendation.domain.MmrReranker;
import com.recosherai.recommendation.persistence.CollaborativeCandidateRepository;
import com.recosherai.recommendation.persistence.CollaborativeCandidateRow;
import com.recosherai.recommendation.persistence.RecommendationCandidateRepository;

/**
 * Combines the Phase 6 content scorer with a bounded item-item collaborative
 * baseline over explicit feedback.
 *
 * <p>Collaborative evidence is optional. When it is absent, the Phase 6
 * response is returned unchanged. When it is present, content and collaborative
 * scores are combined with an evidence-aware weighted average and MMR is
 * applied once to the merged list.</p>
 */
@Service
@Transactional(readOnly = true)
public class HybridRecommendationService {

    private static final Logger log =
            LoggerFactory.getLogger(HybridRecommendationService.class);

    private static final String NO_SEEDS = "no_positive_seeds";
    private static final String INSUFFICIENT_SEEDS = "insufficient_seeds";
    private static final String FEEDBACK_VOLUME_LIMIT = "feedback_volume_limit";
    private static final String NO_SUPPORTED_NEIGHBORS = "no_supported_neighbors";
    private static final String ALL_SUPPRESSED = "all_suppressed";
    private static final String QUERY_TIMEOUT = "query_timeout";
    private static final String QUERY_FAILED = "query_failed";

    private final RecommendationService content;
    private final CollaborativeCandidateRepository collaborativeCandidates;
    private final RecommendationCandidateRepository candidateRepository;
    private final CatalogItemRepository catalogItems;
    private final FeedbackRepository feedback;
    private final RecommendationProperties recommendationProperties;
    private final CollaborativeProperties collaborativeProperties;
    private final HybridProperties hybridProperties;
    private final EmbeddingProperties embeddingProperties;

    public HybridRecommendationService(
            RecommendationService content,
            CollaborativeCandidateRepository collaborativeCandidates,
            RecommendationCandidateRepository candidateRepository,
            CatalogItemRepository catalogItems,
            FeedbackRepository feedback,
            RecommendationProperties recommendationProperties,
            CollaborativeProperties collaborativeProperties,
            HybridProperties hybridProperties,
            EmbeddingProperties embeddingProperties) {
        this.content = content;
        this.collaborativeCandidates = collaborativeCandidates;
        this.candidateRepository = candidateRepository;
        this.catalogItems = catalogItems;
        this.feedback = feedback;
        this.recommendationProperties = recommendationProperties;
        this.collaborativeProperties = collaborativeProperties;
        this.hybridProperties = hybridProperties;
        this.embeddingProperties = embeddingProperties;
    }

    public RecommendationResponse recommend(
            UUID userId,
            RecommendationRequest request,
            List<PositiveSeed> seeds,
            Collection<UUID> engagedItemIds) {
        int limit = resolveLimit(request == null ? null : request.limit());
        boolean diversity = resolveDiversity(request == null ? null : request.diversity());
        List<PositiveSeed> safeSeeds = seeds == null ? List.of() : seeds;
        Collection<UUID> engaged = engagedItemIds == null ? List.of() : engagedItemIds;

        if (request == null) {
            return withCollaborativeMetadata(
                    content.recommend(null, engaged), limit, diversity,
                    0, 0, 0, "no_request");
        }

        String reason = collaborativeReason(safeSeeds);
        if (reason != null) {
            return withCollaborativeMetadata(
                    content.recommend(request, engaged), limit, diversity,
                    safeSeeds.size(), 0, 0, reason);
        }

        List<CollaborativeCandidateRow> rows;
        try {
            rows = collaborativeCandidates.findCandidates(
                    userId,
                    safeSeeds,
                    engaged,
                    collaborativeProperties.saveWeight(),
                    collaborativeProperties.minSupport(),
                    collaborativeProperties.candidateLimit(),
                    collaborativeProperties.queryTimeoutSeconds());
        } catch (QueryTimeoutException exception) {
            log.warn("Collaborative candidate query timed out");
            return withCollaborativeMetadata(
                    content.recommend(request, engaged), limit, diversity,
                    safeSeeds.size(), 0, 0, QUERY_TIMEOUT);
        } catch (DataAccessException exception) {
            log.warn("Collaborative candidate query failed: {}",
                    exception.getClass().getSimpleName());
            return withCollaborativeMetadata(
                    content.recommend(request, engaged), limit, diversity,
                    safeSeeds.size(), 0, 0, QUERY_FAILED);
        }

        List<CollaborativeCandidate> collaborative = rows.stream()
                .map(row -> new CollaborativeCandidate(
                        row.id(),
                        row.rawScore(),
                        ItemItemCollaborativeScorer.normalize(
                                row.rawScore(), row.support(), collaborativeProperties),
                        row.support()))
                .filter(candidate -> candidate.score() > 0.0)
                .toList();

        if (collaborative.isEmpty()) {
            return withCollaborativeMetadata(
                    content.recommend(request, engaged), limit, diversity,
                    safeSeeds.size(), 0, 0, NO_SUPPORTED_NEIGHBORS);
        }

        Map<UUID, CatalogItemSummary> collaborativeItems =
                loadSummaries(collaborative.stream().map(CollaborativeCandidate::id).toList());
        List<CollaborativeCandidate> usable = collaborative.stream()
                .filter(candidate -> collaborativeItems.containsKey(candidate.id()))
                .toList();
        if (usable.isEmpty()) {
            return withCollaborativeMetadata(
                    content.recommend(request, engaged), limit, diversity,
                    safeSeeds.size(), 0, 0, NO_SUPPORTED_NEIGHBORS);
        }

        Map<UUID, Double> negativeSimilarity = negativeSimilarity(
                usable, request == null ? List.of() : request.negativeItemIds());
        Map<UUID, Double> effectiveScores = new LinkedHashMap<>();
        boolean suppressedAny = false;
        for (CollaborativeCandidate candidate : usable) {
            Double negative = negativeSimilarity.get(candidate.id());
            if (HybridRanker.isSuppressed(negative, recommendationProperties)) {
                suppressedAny = true;
                continue;
            }
            effectiveScores.put(
                    candidate.id(),
                    HybridRanker.applyNegativePenalty(
                            candidate.score(), negative, recommendationProperties));
        }

        List<CollaborativeCandidate> active = usable.stream()
                .filter(candidate -> effectiveScores.containsKey(candidate.id()))
                .toList();
        if (active.isEmpty()) {
            RecommendationResponse fallback = content.recommend(request, engaged);
            RecommendationResponse response = withCollaborativeMetadata(
                    fallback, limit, diversity, safeSeeds.size(), usable.size(),
                    maxSupport(usable), ALL_SUPPRESSED);
            return withNotice(response, suppressedAny
                    ? "Some collaborative candidates were suppressed because they "
                            + "were too similar to negative preferences."
                    : null);
        }

        RecommendationRequest contentRequest = new RecommendationRequest(
                request.positiveItemIds(),
                request.negativeItemIds(),
                request.categoryPreferences(),
                request.textPreference(),
                request.category(),
                recommendationProperties.maxLimit(),
                false);

        RecommendationResponse contentResponse;
        try {
            contentResponse = content.recommend(contentRequest, engaged);
        } catch (RuntimeException exception) {
            log.warn("Content recommendation failed during hybrid ranking: {}",
                    exception.getClass().getSimpleName());
            contentResponse = null;
        }

        List<RecommendationItem> contentItems = contentResponse == null
                || "discovery".equals(contentResponse.strategy())
                ? List.of()
                : contentResponse.content();

        Map<UUID, List<String>> contentReasons = new LinkedHashMap<>();
        Map<UUID, CatalogItemSummary> summaries = new LinkedHashMap<>(collaborativeItems);
        for (RecommendationItem item : contentItems) {
            contentReasons.put(item.item().id(), item.reasons());
            summaries.putIfAbsent(item.item().id(), item.item());
        }

        Map<UUID, HybridCandidate> merged = new LinkedHashMap<>();
        for (RecommendationItem item : contentItems) {
            Double contentScore = item.score();
            Set<CandidateSource> sources = sources(item.signals().sources());
            HybridCandidate candidate = new HybridCandidate(
                    item.item().id(),
                    item.item().title(),
                    item.item().categorySlug(),
                    item.item().releaseYear(),
                    HybridRanker.score(contentScore, null, hybridProperties),
                    contentScore,
                    null,
                    0,
                    item.signals().positiveSimilarity(),
                    item.signals().textSimilarity(),
                    item.signals().negativeSimilarity(),
                    null,
                    null,
                    item.signals().categoryMatch(),
                    sources,
                    item.signals().negativePenaltyApplied() ? 1.0 : 0.0,
                    false,
                    false);
            merged.put(candidate.id(), candidate);
        }

        for (CollaborativeCandidate candidate : active) {
            CatalogItemSummary summary = collaborativeItems.get(candidate.id());
            if (summary == null) {
                continue;
            }
            Double collaborativeScore = effectiveScores.get(candidate.id());
            HybridCandidate existing = merged.get(candidate.id());
            if (existing != null) {
                Set<CandidateSource> sources = EnumSet.noneOf(CandidateSource.class);
                sources.addAll(existing.sources());
                sources.add(CandidateSource.COLLABORATIVE);
                merged.put(candidate.id(), new HybridCandidate(
                        existing.id(),
                        existing.title(),
                        existing.categorySlug(),
                        existing.releaseYear(),
                        HybridRanker.score(
                                existing.contentScore(), collaborativeScore, hybridProperties),
                        existing.contentScore(),
                        collaborativeScore,
                        Math.max(existing.collaborativeSupport(), candidate.support()),
                        existing.positiveSimilarity(),
                        existing.textSimilarity(),
                        existing.negativeSimilarity(),
                        existing.bestPositiveItemId(),
                        existing.bestNegativeItemId(),
                        existing.categoryMatch(),
                        sources,
                        existing.negativePenalty(),
                        false,
                        true));
            } else {
                Double negative = negativeSimilarity.get(candidate.id());
                boolean penalized = negative != null
                        && negative >= recommendationProperties.negativeSimilarityThreshold();
                merged.put(candidate.id(), new HybridCandidate(
                        candidate.id(),
                        summary.title(),
                        summary.categorySlug(),
                        summary.releaseYear(),
                        HybridRanker.score(null, collaborativeScore, hybridProperties),
                        null,
                        collaborativeScore,
                        candidate.support(),
                        null,
                        null,
                        negative,
                        null,
                        null,
                        false,
                        EnumSet.of(CandidateSource.COLLABORATIVE),
                        penalized ? 1.0 : 0.0,
                        false,
                        true));
            }
        }

        List<HybridCandidate> ordered = new ArrayList<>(merged.values());
        ordered.sort(ORDER);

        boolean diversityApplied = diversity && ordered.size() > 1;
        if (diversityApplied) {
            Map<UUID, float[]> vectors = loadVectors(
                    ordered.stream().map(HybridCandidate::id).toList());
            if (!vectors.isEmpty()) {
                ordered = MmrReranker.rerank(
                        ordered, vectors, recommendationProperties.mmrLambda());
            } else {
                diversityApplied = false;
            }
        }

        int pageSize = Math.min(limit, ordered.size());
        List<HybridCandidate> page = ordered.subList(0, pageSize);
        List<RecommendationItem> items = new ArrayList<>(page.size());
        for (int index = 0; index < page.size(); index++) {
            HybridCandidate candidate = page.get(index);
            CatalogItemSummary summary = summaries.get(candidate.id());
            if (summary == null) {
                continue;
            }
            items.add(new RecommendationItem(
                    summary,
                    items.size() + 1,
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
                            rounded(candidate.contentScore()),
                            rounded(candidate.collaborativeScore()),
                            candidate.collaborativeSupport(),
                            candidate.collaborativeApplied()),
                    reasons(candidate, contentReasons.get(candidate.id()))));
        }

        boolean contentUsed = !contentItems.isEmpty();
        boolean collaborativeApplied = ordered.stream()
                .anyMatch(HybridCandidate::collaborativeApplied);
        String contentStrategy = contentResponse == null
                ? "discovery"
                : contentResponse.strategy();
        String strategy = contentUsed && collaborativeApplied
                ? "hybrid"
                : collaborativeApplied ? "collaborative" : contentStrategy;
        String contentNotice = contentResponse == null
                ? "Content scoring was unavailable; showing collaborative results "
                        + "from aggregate explicit feedback."
                : contentResponse.notice();
        String notice = hybridNotice(
                contentNotice, contentUsed, collaborativeApplied, suppressedAny);
        RecommendationApplied applied = applied(
                contentResponse == null ? requestApplied(request) : contentResponse.applied(),
                diversity);
        CollaborativeMetadata metadata = new CollaborativeMetadata(
                collaborativeApplied,
                safeSeeds.size(),
                usable.size(),
                collaborativeProperties.minSupport(),
                maxSupport(usable),
                null);

        return new RecommendationResponse(
                strategy,
                (contentResponse != null && contentResponse.personalized())
                        || collaborativeApplied,
                collaborativeApplied
                        ? false
                        : contentResponse != null && contentResponse.fallback(),
                notice,
                applied,
                List.copyOf(items),
                limit,
                ordered.size(),
                diversityApplied,
                diversityApplied ? "mmr" : "none",
                metadata);
    }

    private String collaborativeReason(List<PositiveSeed> seeds) {
        if (seeds.isEmpty()) {
            return NO_SEEDS;
        }
        if (seeds.size() < collaborativeProperties.minSeeds()) {
            return INSUFFICIENT_SEEDS;
        }
        if (feedback.countPositiveFeedback() > collaborativeProperties.maxFeedbackRows()) {
            return FEEDBACK_VOLUME_LIMIT;
        }
        return null;
    }

    private RecommendationResponse withCollaborativeMetadata(
            RecommendationResponse response,
            int limit,
            boolean diversity,
            int seedCount,
            int candidateCount,
            int maxSupport,
            String reason) {
        return new RecommendationResponse(
                response.strategy(),
                response.personalized(),
                response.fallback(),
                response.notice(),
                applied(response.applied(), diversity),
                response.content(),
                limit,
                response.totalElements(),
                response.diversityApplied(),
                response.diversityMethod(),
                new CollaborativeMetadata(
                        false,
                        seedCount,
                        candidateCount,
                        collaborativeProperties.minSupport(),
                        maxSupport,
                        reason));
    }

    private RecommendationResponse withNotice(
            RecommendationResponse response, String notice) {
        if (notice == null) {
            return response;
        }
        String combined = response.notice() == null
                ? notice
                : response.notice() + " " + notice;
        return new RecommendationResponse(
                response.strategy(),
                response.personalized(),
                response.fallback(),
                combined,
                response.applied(),
                response.content(),
                response.limit(),
                response.totalElements(),
                response.diversityApplied(),
                response.diversityMethod(),
                response.collaborative());
    }

    private static String hybridNotice(
            String contentNotice,
            boolean contentUsed,
            boolean collaborativeApplied,
            boolean suppressedAny) {
        List<String> notices = new ArrayList<>();
        if (contentNotice != null && (!collaborativeApplied || contentUsed)) {
            notices.add(contentNotice);
        }
        if (collaborativeApplied && !contentUsed) {
            notices.add("Content evidence was unavailable; showing collaborative "
                    + "results from aggregate explicit feedback.");
        }
        if (suppressedAny) {
            notices.add("Some collaborative candidates were suppressed because "
                    + "they were too similar to negative preferences.");
        }
        return notices.isEmpty() ? null : String.join(" ", notices);
    }

    private static RecommendationApplied requestApplied(RecommendationRequest request) {
        if (request == null) {
            return new RecommendationApplied(
                    null, List.of(), List.of(), List.of(), null, null, false, 0);
        }
        return new RecommendationApplied(
                null,
                request.categoryPreferences() == null ? List.of() : request.categoryPreferences(),
                request.positiveItemIds() == null ? List.of() : request.positiveItemIds(),
                request.negativeItemIds() == null ? List.of() : request.negativeItemIds(),
                request.textPreference(),
                request.category(),
                request.diversity() != null && request.diversity(),
                0);
    }

    private static RecommendationApplied applied(
            RecommendationApplied applied, boolean diversity) {
        if (applied == null) {
            return new RecommendationApplied(
                    null, List.of(), List.of(), List.of(), null, null, diversity, 0);
        }
        return new RecommendationApplied(
                applied.sourceItemId(),
                applied.categoryPreferences(),
                applied.positiveItemIds(),
                applied.negativeItemIds(),
                applied.textPreference(),
                applied.category(),
                diversity,
                applied.negativeSuppressedCount());
    }

    private Map<UUID, CatalogItemSummary> loadSummaries(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CatalogItemSummary> summaries = new LinkedHashMap<>();
        try {
            for (CatalogItem item : catalogItems.findAllWithDetailsByIdIn(ids)) {
                summaries.put(item.getId(), CatalogItemSummary.from(item));
            }
        } catch (DataAccessException exception) {
            log.warn("Collaborative item summary lookup failed: {}",
                    exception.getClass().getSimpleName());
            return Map.of();
        }
        return summaries;
    }

    private Map<UUID, Double> negativeSimilarity(
            List<CollaborativeCandidate> candidates, List<UUID> negativeIds) {
        if (candidates.isEmpty() || negativeIds == null || negativeIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> candidateIds = candidates.stream()
                .map(CollaborativeCandidate::id)
                .toList();
        Set<UUID> ids = new LinkedHashSet<>(candidateIds);
        ids.addAll(negativeIds);
        Map<UUID, float[]> vectors = loadVectors(ids);
        if (vectors.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Double> result = new LinkedHashMap<>();
        for (UUID candidateId : candidateIds) {
            float[] candidate = vectors.get(candidateId);
            if (candidate == null) {
                continue;
            }
            double maximum = 0.0;
            for (UUID negativeId : negativeIds) {
                float[] negative = vectors.get(negativeId);
                if (negative != null) {
                    maximum = Math.max(maximum, MmrReranker.cosine(candidate, negative));
                }
            }
            result.put(candidateId, maximum);
        }
        return result;
    }

    private Map<UUID, float[]> loadVectors(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        try {
            return candidateRepository.findVectors(
                    ids,
                    embeddingProperties.model(),
                    embeddingProperties.modelVersion(),
                    embeddingProperties.dimensions());
        } catch (DataAccessException exception) {
            log.warn("Recommendation vector lookup failed: {}",
                    exception.getClass().getSimpleName());
            return Map.of();
        }
    }

    private static Set<CandidateSource> sources(List<String> rawSources) {
        EnumSet<CandidateSource> sources = EnumSet.noneOf(CandidateSource.class);
        if (rawSources == null) {
            return sources;
        }
        for (String raw : rawSources) {
            switch (raw) {
                case "positive_item" -> sources.add(CandidateSource.POSITIVE_ITEM);
                case "text_preference" -> sources.add(CandidateSource.TEXT_PREFERENCE);
                case "category_preference" -> sources.add(CandidateSource.CATEGORY_PREFERENCE);
                case "collaborative" -> sources.add(CandidateSource.COLLABORATIVE);
                case "discovery" -> sources.add(CandidateSource.DISCOVERY);
                default -> {
                    // Unknown sources are ignored rather than invented.
                }
            }
        }
        return sources;
    }

    private static List<String> reasons(
            HybridCandidate candidate,
            List<String> contentReasons) {
        LinkedHashSet<String> reasons = new LinkedHashSet<>();
        if (contentReasons != null) {
            reasons.addAll(contentReasons);
        }
        if (candidate.collaborativeApplied()) {
            String support = candidate.collaborativeSupport() == 1
                    ? "1 other user"
                    : candidate.collaborativeSupport() + " other users";
            reasons.add("Users with overlapping explicit feedback also preferred this "
                    + "item (" + support + ", collaborative score "
                    + format(candidate.collaborativeScore()) + ").");
            if (candidate.contentScore() != null) {
                reasons.add("Combined content and collaborative evidence.");
            }
        }
        if (reasons.isEmpty()) {
            reasons.add(candidate.collaborativeApplied()
                    ? "Recommended by aggregate explicit-feedback co-preference."
                    : "Recommended by the configured content signals.");
        }
        return List.copyOf(reasons);
    }

    private int resolveLimit(Integer rawLimit) {
        int limit = rawLimit == null
                ? recommendationProperties.defaultLimit()
                : rawLimit;
        return Math.min(Math.max(1, limit), recommendationProperties.maxLimit());
    }

    private boolean resolveDiversity(Boolean rawDiversity) {
        return rawDiversity == null
                ? recommendationProperties.defaultDiversity()
                : rawDiversity;
    }

    private static int maxSupport(List<CollaborativeCandidate> candidates) {
        return candidates.stream()
                .mapToInt(CollaborativeCandidate::support)
                .max()
                .orElse(0);
    }

    private static String format(Double value) {
        if (value == null) {
            return "unknown";
        }
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static Double rounded(Double value) {
        if (value == null) {
            return null;
        }
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }

    private static final Comparator<HybridCandidate> ORDER =
            Comparator.comparingDouble(HybridCandidate::score)
                    .reversed()
                    .thenComparing(
                            HybridCandidate::collaborativeSupport,
                            Comparator.reverseOrder())
                    .thenComparing(
                            HybridCandidate::contentScore,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(
                            HybridCandidate::collaborativeScore,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(HybridCandidate::id);
}

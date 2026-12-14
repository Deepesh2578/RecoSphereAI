package com.recosherai.identity.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.identity.config.PersonalizationProperties;
import com.recosherai.identity.persistence.FeedbackRepository;
import com.recosherai.identity.persistence.PositiveSeed;
import com.recosherai.recommendation.api.RecommendationRequest;
import com.recosherai.recommendation.api.RecommendationResponse;
import com.recosherai.recommendation.service.HybridRecommendationService;

/**
 * Bridges persisted, explicit user preferences to the Phase 6 content-based
 * recommender. It does not change scoring, candidate generation, thresholds, or
 * MMR; it only assembles a bounded request from the authenticated user's own
 * stored data.
 */
@Service
@Transactional(readOnly = true)
public class PersonalizedRecommendationService {

    private static final String NO_SIGNALS_NOTICE =
            "No stored preferences or feedback yet. Showing deterministic "
                    + "discovery results instead.";

    private final PreferenceService preferences;
    private final FeedbackRepository feedback;
    private final HybridRecommendationService recommendations;
    private final PersonalizationProperties properties;

    public PersonalizedRecommendationService(
            PreferenceService preferences,
            FeedbackRepository feedback,
            HybridRecommendationService recommendations,
            PersonalizationProperties properties) {
        this.preferences = preferences;
        this.feedback = feedback;
        this.recommendations = recommendations;
        this.properties = properties;
    }

    public RecommendationResponse recommend(
            UUID userId, String category, Integer limit, Boolean diversity) {
        List<String> categoryPreferences = preferences.storedCategorySlugs(userId);
        String textPreference = preferences.storedTextPreference(userId);
        List<PositiveSeed> seeds = feedback.findPositiveSeeds(
                userId, properties.maxPositiveItems());
        List<UUID> positive = seeds.stream().map(PositiveSeed::itemId).toList();
        List<UUID> negative = feedback.findNegativeItemIds(
                userId, properties.maxNegativeItems());
        List<UUID> engaged = properties.excludeEngagedItems()
                ? feedback.findEngagedItemIds(userId, properties.maxExclusions())
                : List.of();

        boolean hasSignals = !categoryPreferences.isEmpty()
                || textPreference != null
                || !positive.isEmpty()
                || !negative.isEmpty();

        RecommendationRequest request = new RecommendationRequest(
                positive,
                negative,
                categoryPreferences,
                textPreference,
                category,
                limit,
                diversity);

        RecommendationResponse response = recommendations.recommend(
                userId, request, seeds, engaged);
        if (!hasSignals) {
            return new RecommendationResponse(
                    response.strategy(),
                    false,
                    true,
                    NO_SIGNALS_NOTICE,
                    response.applied(),
                    response.content(),
                    response.limit(),
                    response.totalElements(),
                    response.diversityApplied(),
                    response.diversityMethod(),
                    response.collaborative());
        }

        List<String> notices = new ArrayList<>();
        if (feedback.countPositiveByUserId(userId) > positive.size()) {
            notices.add("Using your " + positive.size()
                    + " most recent positive item signals.");
        }
        if (feedback.countNegativeByUserId(userId) > negative.size()) {
            notices.add("Using your " + negative.size()
                    + " most recent negative item signals.");
        }
        if (properties.excludeEngagedItems()
                && feedback.countByUserId(userId) > engaged.size()) {
            notices.add("Items beyond the " + engaged.size()
                    + " most recent feedback entries could still appear.");
        }
        if (response.notice() != null) {
            notices.add(response.notice());
        }
        if (notices.isEmpty()) {
            return response;
        }
        return new RecommendationResponse(
                response.strategy(),
                response.personalized(),
                response.fallback(),
                String.join(" ", notices),
                response.applied(),
                response.content(),
                response.limit(),
                response.totalElements(),
                response.diversityApplied(),
                response.diversityMethod(),
                response.collaborative());
    }
}

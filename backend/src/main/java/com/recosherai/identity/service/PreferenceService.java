package com.recosherai.identity.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.catalog.domain.Category;
import com.recosherai.catalog.repository.CategoryRepository;
import com.recosherai.identity.api.CategoryPreferenceResponse;
import com.recosherai.identity.api.PreferencesResponse;
import com.recosherai.identity.api.UpdatePreferencesRequest;
import com.recosherai.identity.config.PersonalizationProperties;
import com.recosherai.identity.persistence.CategoryRef;
import com.recosherai.identity.persistence.FeedbackRepository;
import com.recosherai.identity.persistence.PreferenceRepository;

@Service
@Transactional(readOnly = true)
public class PreferenceService {

    private final PreferenceRepository preferences;
    private final FeedbackRepository feedback;
    private final CategoryRepository categories;
    private final PersonalizationProperties properties;

    public PreferenceService(
            PreferenceRepository preferences,
            FeedbackRepository feedback,
            CategoryRepository categories,
            PersonalizationProperties properties) {
        this.preferences = preferences;
        this.feedback = feedback;
        this.categories = categories;
        this.properties = properties;
    }

    public PreferencesResponse get(UUID userId) {
        List<CategoryPreferenceResponse> categoryResponses = preferences.findCategories(userId)
                .stream()
                .map(category -> new CategoryPreferenceResponse(category.slug(), category.name()))
                .toList();
        return new PreferencesResponse(
                categoryResponses,
                preferences.findTextPreference(userId).orElse(null),
                feedback.findPositiveItemIds(userId, properties.maxExclusions()),
                feedback.findNegativeItemIds(userId, properties.maxExclusions()),
                preferences.findUpdatedAt(userId));
    }

    /**
     * PUT semantics: the supplied category set and text replace the stored
     * values. An omitted or null list clears categories; blank text clears text.
     * Item preferences are managed through the feedback endpoints, not here.
     */
    @Transactional
    public PreferencesResponse update(UUID userId, UpdatePreferencesRequest request) {
        List<String> slugs = normalizeCategories(request.categoryPreferences());
        List<UUID> categoryIds = new ArrayList<>(slugs.size());
        for (String slug : slugs) {
            Category category = categories.findBySlug(slug)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Unknown category slug '" + slug + "'"));
            categoryIds.add(category.getId());
        }

        preferences.upsertTextPreference(userId, normalizeText(request.textPreference()));
        preferences.replaceCategories(userId, categoryIds);
        return get(userId);
    }

    @Transactional
    public void clear(UUID userId) {
        preferences.clear(userId);
    }

    public List<String> storedCategorySlugs(UUID userId) {
        return preferences.findCategories(userId).stream()
                .map(CategoryRef::slug)
                .toList();
    }

    public String storedTextPreference(UUID userId) {
        return preferences.findTextPreference(userId).orElse(null);
    }

    private List<String> normalizeCategories(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String value : raw) {
            if (value == null || value.isBlank()) {
                continue;
            }
            unique.add(value.trim().toLowerCase(Locale.ROOT));
        }
        if (unique.size() > properties.maxCategoryPreferences()) {
            throw new IllegalArgumentException(
                    "At most " + properties.maxCategoryPreferences()
                            + " category preferences are allowed");
        }
        return List.copyOf(unique);
    }

    private String normalizeText(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().replaceAll("\\s+", " ");
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > properties.maxTextLength()) {
            throw new IllegalArgumentException(
                    "Preference text must be " + properties.maxTextLength()
                            + " characters or fewer");
        }
        return value;
    }
}

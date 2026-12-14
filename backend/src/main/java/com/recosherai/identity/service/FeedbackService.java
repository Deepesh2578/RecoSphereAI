package com.recosherai.identity.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.catalog.api.CatalogItemSummary;
import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.service.CatalogNotFoundException;
import com.recosherai.identity.api.FeedbackActionRequest;
import com.recosherai.identity.api.FeedbackResponse;
import com.recosherai.identity.domain.FeedbackAction;
import com.recosherai.identity.persistence.FeedbackRepository;
import com.recosherai.identity.persistence.StoredFeedback;

@Service
@Transactional(readOnly = true)
public class FeedbackService {

    private static final int MAX_LIST_SIZE = 500;

    private final FeedbackRepository feedback;
    private final CatalogItemRepository catalogItems;

    public FeedbackService(FeedbackRepository feedback, CatalogItemRepository catalogItems) {
        this.feedback = feedback;
        this.catalogItems = catalogItems;
    }

    /**
     * Apply an idempotent explicit-feedback action. Returns empty when the
     * action removed the feedback row.
     */
    @Transactional
    public Optional<FeedbackResponse> apply(UUID userId, FeedbackActionRequest request) {
        CatalogItem item = catalogItems.findById(request.itemId())
                .orElseThrow(() -> CatalogNotFoundException.item(request.itemId()));

        if (request.action() != FeedbackAction.REMOVE_FEEDBACK && !item.isActive()) {
            throw new IllegalArgumentException(
                    "Feedback can only be added to active catalog items");
        }

        switch (request.action()) {
            case LIKE -> feedback.like(userId, item.getId());
            case DISLIKE -> feedback.dislike(userId, item.getId());
            case SAVE -> feedback.save(userId, item.getId());
            case REMOVE_FEEDBACK -> {
                feedback.remove(userId, item.getId());
                return Optional.empty();
            }
        }

        StoredFeedback stored = feedback.find(userId, item.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "Feedback was not persisted"));
        return Optional.of(toResponse(item, stored));
    }

    public List<FeedbackResponse> list(UUID userId) {
        List<StoredFeedback> stored = feedback.findByUserId(userId, MAX_LIST_SIZE);
        if (stored.isEmpty()) {
            return List.of();
        }
        List<UUID> itemIds = stored.stream().map(StoredFeedback::itemId).toList();
        Map<UUID, CatalogItem> items = new LinkedHashMap<>();
        for (CatalogItem item : catalogItems.findAllWithDetailsByIdIn(itemIds)) {
            items.put(item.getId(), item);
        }
        return stored.stream()
                .filter(entry -> items.containsKey(entry.itemId()))
                .map(entry -> toResponse(items.get(entry.itemId()), entry))
                .toList();
    }

    @Transactional
    public void remove(UUID userId, UUID itemId) {
        feedback.remove(userId, itemId);
    }

    private FeedbackResponse toResponse(CatalogItem item, StoredFeedback stored) {
        return new FeedbackResponse(
                CatalogItemSummary.from(item),
                stored.sentiment(),
                stored.saved(),
                stored.createdAt(),
                stored.updatedAt());
    }
}

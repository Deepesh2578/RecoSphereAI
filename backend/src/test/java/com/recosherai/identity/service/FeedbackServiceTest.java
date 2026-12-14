package com.recosherai.identity.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.domain.Category;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.service.CatalogNotFoundException;
import com.recosherai.identity.api.FeedbackActionRequest;
import com.recosherai.identity.api.FeedbackResponse;
import com.recosherai.identity.domain.FeedbackAction;
import com.recosherai.identity.persistence.FeedbackRepository;
import com.recosherai.identity.persistence.StoredFeedback;

class FeedbackServiceTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID itemId = UUID.randomUUID();

    private final FeedbackRepository feedback = mock(FeedbackRepository.class);
    private final CatalogItemRepository items = mock(CatalogItemRepository.class);
    private final FeedbackService service = new FeedbackService(feedback, items);

    private CatalogItem item;

    @BeforeEach
    void setUp() {
        Category category = mock(Category.class);
        when(category.getId()).thenReturn(UUID.randomUUID());
        when(category.getSlug()).thenReturn("movies");
        when(category.getName()).thenReturn("Movies");

        item = mock(CatalogItem.class);
        when(item.getId()).thenReturn(itemId);
        when(item.getTitle()).thenReturn("Lantern Harbor");
        when(item.getCategory()).thenReturn(category);
        when(item.getTags()).thenReturn(Set.of("mystery"));
        when(item.getCreatedAt()).thenReturn(Instant.now());
        when(item.getUpdatedAt()).thenReturn(Instant.now());
        when(item.isActive()).thenReturn(true);
        when(items.findById(itemId)).thenReturn(Optional.of(item));
    }

    @Test
    void likeIsIdempotentAndReturnsTheStoredState() {
        when(feedback.find(userId, itemId)).thenReturn(Optional.of(
                new StoredFeedback(itemId, "LIKE", false, Instant.now(), Instant.now())));

        FeedbackResponse first = service.apply(
                userId, new FeedbackActionRequest(itemId, FeedbackAction.LIKE)).orElseThrow();
        FeedbackResponse second = service.apply(
                userId, new FeedbackActionRequest(itemId, FeedbackAction.LIKE)).orElseThrow();

        assertThat(first.sentiment()).isEqualTo("LIKE");
        assertThat(second.sentiment()).isEqualTo("LIKE");
        verify(feedback, org.mockito.Mockito.times(2)).like(userId, itemId);
    }

    @Test
    void dislikeClearsSavedAndIsNegativeEvidence() {
        when(feedback.find(userId, itemId)).thenReturn(Optional.of(
                new StoredFeedback(itemId, "DISLIKE", false, Instant.now(), Instant.now())));

        FeedbackResponse response = service.apply(
                userId, new FeedbackActionRequest(itemId, FeedbackAction.DISLIKE)).orElseThrow();

        assertThat(response.sentiment()).isEqualTo("DISLIKE");
        assertThat(response.saved()).isFalse();
        verify(feedback).dislike(userId, itemId);
    }

    @Test
    void saveIsIndependentExplicitFeedback() {
        when(feedback.find(userId, itemId)).thenReturn(Optional.of(
                new StoredFeedback(itemId, "LIKE", true, Instant.now(), Instant.now())));

        FeedbackResponse response = service.apply(
                userId, new FeedbackActionRequest(itemId, FeedbackAction.SAVE)).orElseThrow();

        assertThat(response.saved()).isTrue();
        verify(feedback).save(userId, itemId);
    }

    @Test
    void removeFeedbackDeletesTheRowAndReturnsEmpty() {
        Optional<FeedbackResponse> response = service.apply(
                userId, new FeedbackActionRequest(itemId, FeedbackAction.REMOVE_FEEDBACK));

        assertThat(response).isEmpty();
        verify(feedback).remove(userId, itemId);
    }

    @Test
    void feedbackOnInactiveItemsIsRejectedButRemovalIsAllowed() {
        when(item.isActive()).thenReturn(false);

        assertThatThrownBy(() -> service.apply(
                userId, new FeedbackActionRequest(itemId, FeedbackAction.LIKE)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.apply(
                userId, new FeedbackActionRequest(itemId, FeedbackAction.REMOVE_FEEDBACK)))
                .isEmpty();
    }

    @Test
    void unknownItemsAreRejected() {
        UUID unknown = UUID.randomUUID();
        when(items.findById(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.apply(
                userId, new FeedbackActionRequest(unknown, FeedbackAction.LIKE)))
                .isInstanceOf(CatalogNotFoundException.class);
        verifyNoInteractions(feedback);
    }
}

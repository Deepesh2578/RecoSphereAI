package com.recosherai.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.recosherai.catalog.api.CatalogItemDetail;
import com.recosherai.catalog.api.CatalogItemRequest;
import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.domain.Category;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.repository.CategoryRepository;

class CatalogServiceTest {

    private CatalogItemRepository items;
    private CategoryRepository categories;
    private CatalogService service;
    private Category category;
    private UUID categoryId;

    @BeforeEach
    void setUp() {
        items = mock(CatalogItemRepository.class);
        categories = mock(CategoryRepository.class);
        service = new CatalogService(items, categories);

        category = mock(Category.class);
        categoryId = UUID.randomUUID();
        when(category.getId()).thenReturn(categoryId);
        when(category.getSlug()).thenReturn("test-category");
        when(category.getName()).thenReturn("Test Category");
        when(categories.findById(categoryId)).thenReturn(Optional.of(category));
        when(items.save(any(CatalogItem.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createNormalizesTitleAndTags() {
        CatalogItemRequest request = new CatalogItemRequest(
                "  Example Item  ",
                "  A description  ",
                categoryId,
                2024,
                null,
                Set.of("  Sci-Fi ", "DRAMA", "sci-fi"));

        CatalogItemDetail detail = service.create(request);

        assertThat(detail.title()).isEqualTo("Example Item");
        assertThat(detail.description()).isEqualTo("A description");
        assertThat(detail.active()).isTrue();
        assertThat(detail.tags()).containsExactly("drama", "sci-fi");
    }

    @Test
    void updateRejectsMissingItem() {
        UUID id = UUID.randomUUID();
        when(items.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(id, new CatalogItemRequest(
                "Title", null, categoryId, null, true, Set.of())))
                .isInstanceOf(CatalogNotFoundException.class)
                .hasMessageContaining(id.toString());
    }

    @Test
    void deactivateMarksItemInactive() {
        UUID id = UUID.randomUUID();
        CatalogItem item = new CatalogItem();
        item.setTitle("Active item");
        item.setCategory(category);
        when(items.findById(id)).thenReturn(Optional.of(item));

        service.deactivate(id);

        assertThat(item.isActive()).isFalse();
        verify(items).save(item);
    }

    @Test
    void createRejectsMissingCategory() {
        UUID missing = UUID.randomUUID();
        when(categories.findById(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CatalogItemRequest(
                "Title", null, missing, null, true, Set.of())))
                .isInstanceOf(CatalogNotFoundException.class)
                .hasMessageContaining("Category not found");
    }
}

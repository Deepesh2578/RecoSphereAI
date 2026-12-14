package com.recosherai.catalog.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.recosherai.catalog.api.CatalogItemDetail;
import com.recosherai.catalog.api.CatalogItemRequest;
import com.recosherai.catalog.api.CatalogItemSummary;
import com.recosherai.catalog.api.CategoryResponse;
import com.recosherai.catalog.domain.CatalogItem;
import com.recosherai.catalog.domain.Category;
import com.recosherai.catalog.repository.CatalogItemRepository;
import com.recosherai.catalog.repository.CatalogSpecifications;
import com.recosherai.catalog.repository.CategoryRepository;
import com.recosherai.common.api.PageResponse;

@Service
@Transactional(readOnly = true)
public class CatalogService {

    private static final Set<String> SORTABLE_FIELDS =
            Set.of("title", "releaseYear", "createdAt", "updatedAt");

    private final CatalogItemRepository items;
    private final CategoryRepository categories;

    public CatalogService(CatalogItemRepository items, CategoryRepository categories) {
        this.items = items;
        this.categories = categories;
    }

    public PageResponse<CatalogItemSummary> list(
            String query, String categorySlug, String tag, Boolean active,
            int page, int size, String sort) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be greater than or equal to 0");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("size must be between 1 and 100");
        }

        Pageable pageable = PageRequest.of(page, size, parseSort(sort));
        Page<CatalogItem> results = items.findAll(
                CatalogSpecifications.filtered(query, categorySlug, tag, active),
                pageable);
        return PageResponse.from(results.map(this::toSummary));
    }

    public CatalogItemDetail get(UUID id) {
        return toDetail(findItem(id));
    }

    public List<CategoryResponse> categories() {
        return categories.findAll(Sort.by(Sort.Direction.ASC, "name")).stream()
                .map(this::toCategory)
                .toList();
    }

    @Transactional
    public CatalogItemDetail create(CatalogItemRequest request) {
        Category category = findCategory(request.categoryId());

        CatalogItem item = new CatalogItem();
        item.setTitle(request.title().trim());
        item.setDescription(trimToNull(request.description()));
        item.setCategory(category);
        item.setReleaseYear(request.releaseYear());
        item.setActive(request.active() == null || request.active());
        item.getTags().addAll(normalizeTags(request.tags()));

        return toDetail(items.save(item));
    }

    @Transactional
    public CatalogItemDetail update(UUID id, CatalogItemRequest request) {
        CatalogItem item = findItem(id);
        Category category = findCategory(request.categoryId());

        item.setTitle(request.title().trim());
        item.setDescription(trimToNull(request.description()));
        item.setCategory(category);
        item.setReleaseYear(request.releaseYear());
        if (request.active() != null) {
            item.setActive(request.active());
        }

        item.getTags().clear();
        item.getTags().addAll(normalizeTags(request.tags()));

        return toDetail(items.save(item));
    }

    /**
     * Soft deletion: the item is retained for future interaction/history
     * consistency and marked inactive.
     */
    @Transactional
    public void deactivate(UUID id) {
        CatalogItem item = findItem(id);
        item.setActive(false);
        items.save(item);
    }

    static Sort parseSort(String sort) {
        String value = (sort == null || sort.isBlank()) ? "createdAt,desc" : sort.trim();
        String[] parts = value.split(",", -1);

        if (parts.length > 2) {
            throw new IllegalArgumentException(
                    "Invalid sort format. Use 'field,asc' or 'field,desc'.");
        }

        String field = parts[0].trim();
        if (!SORTABLE_FIELDS.contains(field)) {
            throw new IllegalArgumentException(
                    "Unsupported sort field '" + field + "'. Allowed: "
                            + String.join(", ", SORTABLE_FIELDS));
        }

        Sort.Direction direction = Sort.Direction.ASC;
        if (parts.length == 2) {
            direction = Sort.Direction.fromOptionalString(parts[1].trim())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Invalid sort direction '" + parts[1].trim()
                                    + "'. Use 'asc' or 'desc'."));
        }

        return Sort.by(direction, field);
    }

    private CatalogItem findItem(UUID id) {
        return items.findById(Objects.requireNonNull(id))
                .orElseThrow(() -> CatalogNotFoundException.item(id));
    }

    private Category findCategory(UUID id) {
        return categories.findById(Objects.requireNonNull(id))
                .orElseThrow(() -> CatalogNotFoundException.category(id));
    }

    private static Set<String> normalizeTags(Set<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return new LinkedHashSet<>();
        }

        return tags.stream()
                .filter(Objects::nonNull)
                .map(tag -> tag.trim().toLowerCase(Locale.ROOT))
                .filter(tag -> !tag.isEmpty())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private CatalogItemSummary toSummary(CatalogItem item) {
        return CatalogItemSummary.from(item);
    }

    private CatalogItemDetail toDetail(CatalogItem item) {
        return new CatalogItemDetail(
                item.getId(),
                item.getTitle(),
                item.getDescription(),
                item.getCategory().getId(),
                item.getCategory().getSlug(),
                item.getCategory().getName(),
                item.getReleaseYear(),
                item.isActive(),
                sortedTags(item),
                item.getCreatedAt(),
                item.getUpdatedAt());
    }

    private static List<String> sortedTags(CatalogItem item) {
        return item.getTags().stream().sorted().toList();
    }

    private CategoryResponse toCategory(Category category) {
        return new CategoryResponse(
                category.getId(),
                category.getSlug(),
                category.getName(),
                category.getDescription());
    }
}

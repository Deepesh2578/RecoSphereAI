package com.recosherai.search.persistence;

import java.util.List;

import com.recosherai.search.domain.SearchCandidate;

/**
 * PostgreSQL full-text retrieval over title, description, category name, and
 * tags. Title terms carry the highest weight.
 */
public interface LexicalSearchRepository {

    List<SearchCandidate> search(
            String query,
            boolean active,
            String categorySlug,
            int limit);

    default List<SearchCandidate> search(String query, boolean active, int limit) {
        return search(query, active, null, limit);
    }
}

package com.recosherai.recommendation.domain;

import java.util.UUID;

/**
 * Minimal contract shared by content and hybrid candidates so the MMR
 * reranker can operate on either without duplicating logic.
 */
public interface RankedCandidate {

    UUID id();

    double score();
}

package com.recosherai.embedding.service;

/**
 * Raised when embedding metadata is requested for an item that has no
 * embedding row for the configured model.
 */
public class EmbeddingNotFoundException extends RuntimeException {

    public EmbeddingNotFoundException(String message) {
        super(message);
    }
}

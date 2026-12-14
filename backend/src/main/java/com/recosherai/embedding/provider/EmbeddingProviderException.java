package com.recosherai.embedding.provider;

/**
 * Raised when an embedding provider is unreachable, returns an error, or
 * returns a response that cannot be validated. Messages never include the
 * input text.
 */
public class EmbeddingProviderException extends RuntimeException {

    public EmbeddingProviderException(String message) {
        super(message);
    }

    public EmbeddingProviderException(String message, Throwable cause) {
        super(message, cause);
    }
}

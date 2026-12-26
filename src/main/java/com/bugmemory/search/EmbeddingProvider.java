package com.bugmemory.search;

import java.util.Optional;

/**
 * Configurable embedding provider abstraction (OpenAI, Ollama local, or disabled).
 */
public interface EmbeddingProvider {

    Optional<float[]> embed(String redactedText);

    default boolean isEnabled() {
        return false;
    }
}

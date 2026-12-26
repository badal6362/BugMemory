package com.bugmemory.explain;

import java.util.Optional;
import reactor.core.publisher.Flux;

/**
 * Tool-less, network-isolated LLM provider abstraction for generating
 * strictly schema-constrained fix explanations from retrieved evidence.
 */
public interface LlmProvider {

    boolean isEnabled();

    Optional<String> completeStrictJson(String systemPrompt, String userPrompt);

    Flux<String> streamStrictJson(String systemPrompt, String userPrompt);
}

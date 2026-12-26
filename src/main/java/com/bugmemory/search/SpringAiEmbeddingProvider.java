package com.bugmemory.search;

import com.bugmemory.redact.RedactionService;
import java.util.Optional;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Spring AI implementation of {@link EmbeddingProvider}. Redacts and bounds
 * text before sending to the configured OpenAI or Ollama embedding model.
 */
@Service
public class SpringAiEmbeddingProvider implements EmbeddingProvider {

    private static final int MAX_EMBED_CHARS = 6000;

    private final Optional<EmbeddingModel> embeddingModel;
    private final RedactionService redactionService;

    public SpringAiEmbeddingProvider(
            ObjectProvider<EmbeddingModel> embeddingModelProvider,
            RedactionService redactionService
    ) {
        this.embeddingModel = Optional.ofNullable(embeddingModelProvider.getIfAvailable());
        this.redactionService = redactionService;
    }

    @Override
    public boolean isEnabled() {
        return embeddingModel.isPresent();
    }

    @Override
    public Optional<float[]> embed(String rawText) {
        if (embeddingModel.isEmpty() || rawText == null || rawText.isBlank()) {
            return Optional.empty();
        }
        String redacted = redactionService.redact(rawText);
        String bounded = redacted.length() > MAX_EMBED_CHARS
                ? redacted.substring(0, MAX_EMBED_CHARS)
                : redacted;
        return Optional.of(embeddingModel.get().embed(bounded));
    }
}

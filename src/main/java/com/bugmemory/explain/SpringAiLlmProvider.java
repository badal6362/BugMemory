package com.bugmemory.explain;

import java.util.Optional;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * Spring AI implementation of {@link LlmProvider}. Explicitly constructs
 * {@link ChatClient} with zero tools, zero function callbacks, and zero advisors.
 */
@Service
public class SpringAiLlmProvider implements LlmProvider {

    private final Optional<ChatClient> chatClient;

    public SpringAiLlmProvider(ObjectProvider<ChatModel> chatModelProvider) {
        ChatModel model = chatModelProvider.orderedStream().findFirst().orElse(null);
        this.chatClient = Optional.ofNullable(model)
                .map(m -> ChatClient.builder(m).build());
    }

    @Override
    public boolean isEnabled() {
        return chatClient.isPresent();
    }

    @Override
    public Optional<String> completeStrictJson(String systemPrompt, String userPrompt) {
        if (chatClient.isEmpty()) {
            return Optional.empty();
        }
        String response = chatClient.get()
                .prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .call()
                .content();
        return Optional.ofNullable(response);
    }

    @Override
    public Flux<String> streamStrictJson(String systemPrompt, String userPrompt) {
        if (chatClient.isEmpty()) {
            return Flux.empty();
        }
        return chatClient.get()
                .prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .stream()
                .content();
    }
}

package org.openfinance.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Gives Spring AOT a concrete proxy target while the provider remains selectable at startup. */
@RequiredArgsConstructor
public class ConfiguredAIProvider implements AIProvider {
    private final AIProvider provider;

    @Override
    public String instructions(String context) {
        return provider.instructions(context);
    }

    @Override
    public Mono<String> sendPrompt(String prompt, String context) {
        return provider.sendPrompt(prompt, context);
    }

    @Override
    public Mono<String> searchWeb(WebSearchQuery query) {
        return provider.searchWeb(query);
    }

    @Override
    public int inputTokenBudget() {
        return provider.inputTokenBudget();
    }

    @Override
    public int chatTextTokens(String text) {
        return provider.chatTextTokens(text);
    }

    @Override
    public Mono<String> chat(ChatInput input) {
        return provider.chat(input);
    }

    @Override
    public boolean supportsToolChat() {
        return provider.supportsToolChat();
    }

    @Override
    public Mono<AgentTools.Step> toolChat(
            ChatInput input, List<AgentTools.Round> rounds, int allowance) {
        return provider.toolChat(input, rounds, allowance);
    }

    @Override
    public Mono<String> sendStructuredPrompt(String prompt, String context, JsonNode schema) {
        return provider.sendStructuredPrompt(prompt, context, schema);
    }

    @Override
    public Flux<String> streamResponse(String prompt, String context) {
        return provider.streamResponse(prompt, context);
    }

    @Override
    public Mono<Boolean> isAvailable() {
        return provider.isAvailable();
    }

    @Override
    public String getProviderName() {
        return provider.getProviderName();
    }
}

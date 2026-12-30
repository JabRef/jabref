package org.jabref.logic.ai;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.model.ai.llm.LlmProviderType;

import org.jspecify.annotations.Nullable;

/// Runtime representation of a configured AI agent, pairing a live [ChatModel] with its
/// provider metadata, system prompt, and RAG retrieval parameters.
public record AiAgent(
        String id,
        String name,
        String providerLabel,
        LlmProviderType providerType,
        ChatModel chatModel,
        String systemPrompt,
        @Nullable Double temperature,
        int contextWindowSize,
        int ragMaxResultsCount,
        double ragMinScore
) {
}

package org.jabref.logic.ai.chatting;

import org.jabref.logic.ai.tokenization.logic.TokenEstimator;
import org.jabref.model.ai.llm.LlmProviderType;

// [impl->feat~ai.llms~1]
public interface ChatModel extends dev.langchain4j.model.chat.ChatModel {
    TokenEstimator getTokenizer();

    LlmProviderType getLlmProviderType();

    String getName();

    int getContextWindowSize();
}

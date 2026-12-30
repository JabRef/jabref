package org.jabref.logic.ai.chatting;

import org.jabref.model.ai.llm.LlmProviderType;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PredefinedChatModelUtilTest {
    @Test
    void knownModelUsesItsContextWindowSize() {
        assertEquals(1050000, PredefinedChatModelUtil.getContextWindowSize(LlmProviderType.OPEN_AI, "gpt-6.2-sol"));
    }

    @Test
    void unknownModelUses64k() {
        assertEquals(65536, PredefinedChatModelUtil.getContextWindowSize(LlmProviderType.OPEN_AI, "granite4.2:8b"));
    }
}

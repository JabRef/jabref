package org.jabref.logic.ai.chatting.util;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.model.ai.llm.AiProvider;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatModelFactoryTest {

    @Test
    void createWithSupplierDefersApiKeyLookupUntilChat() {
        AtomicInteger keyLookups = new AtomicInteger();

        try (ChatModel chatModel = ChatModelFactory.create(
                AiProvider.OPEN_AI,
                "gpt-4o-mini",
                () -> {
                    keyLookups.incrementAndGet();
                    return "test-api-key";
                },
                0.0,
                "http://127.0.0.1:1",
                4096,
                TokenEstimatorKind.AVERAGE
        )) {
            assertEquals(AiProvider.OPEN_AI, chatModel.getAiProvider());
            assertEquals("gpt-4o-mini", chatModel.getName());
            assertEquals(4096, chatModel.getContextWindowSize());
            assertNotNull(chatModel.getTokenizer());
            assertEquals(0, keyLookups.get());

            assertThrows(RuntimeException.class, () -> chatModel.chat(List.of(UserMessage.from("Hello"))));
            assertEquals(1, keyLookups.get());

            // Subsequent chat calls reuse the constructed delegate without re-reading the key
            assertThrows(RuntimeException.class, () -> chatModel.chat(List.of(UserMessage.from("Hello again"))));
            assertEquals(1, keyLookups.get());
        }
    }

    @Test
    void createWithAiPreferencesDoesNotReadKeyringUpfront() {
        AiPreferences aiPreferences = mock(AiPreferences.class);
        when(aiPreferences.getAiProvider()).thenReturn(AiProvider.OPEN_AI);
        when(aiPreferences.getSelectedChatModel()).thenReturn("gpt-4o-mini");
        when(aiPreferences.getTemperature()).thenReturn(0.0);
        when(aiPreferences.getSelectedApiBaseUrl()).thenReturn("http://127.0.0.1:1");
        when(aiPreferences.getContextWindowSize()).thenReturn(4096);
        when(aiPreferences.getTokenEstimatorKind()).thenReturn(TokenEstimatorKind.AVERAGE);

        try (ChatModel chatModel = ChatModelFactory.create(aiPreferences)) {
            assertEquals(AiProvider.OPEN_AI, chatModel.getAiProvider());
            verify(aiPreferences, never()).getApiKeyForAiProvider(any());
        }
    }
}

package org.jabref.logic.ai.chatting.util;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.model.ai.llm.AiProvider;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
class ChatModelFactoryTest {

    /// Building a model must not fail on module-path service loading (e.g., a missing `uses` for Mistral AI's builder factory)
    @ParameterizedTest
    @EnumSource(AiProvider.class)
    void createDoesNotThrow(AiProvider provider) {
        ChatModel model = ChatModelFactory.create(provider, "model", "key", 0.7, provider.getApiUrl(), 4096, TokenEstimatorKind.AVERAGE);
        assertEquals("model", model.getName());
    }

    @Test
    void langChainChatLoadsObservabilityProvidersOnModulePath() {
        var model = new dev.langchain4j.model.chat.ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                return ChatResponse.builder().aiMessage(AiMessage.from("OK")).build();
            }
        };

        assertEquals("OK", model.chat(List.of(UserMessage.from("Reply with OK."))).aiMessage().text());
    }

    @Test
    void createDebugChatModel() {
        // [utest->req~ai.llms.providers.debug~1]
        ChatModel chatModel = ChatModelFactory.create(
                AiProvider.DEBUG,
                "debug",
                "",
                0.7,
                "",
                128000,
                TokenEstimatorKind.WORDS
        );
        assertNotNull(chatModel);
        assertEquals(AiProvider.DEBUG, chatModel.getAiProvider());
        assertEquals("debug", chatModel.getName());
        assertEquals(128000, chatModel.getContextWindowSize());

        ChatResponse response = chatModel.chat(List.of(
                new SystemMessage("test system"),
                new UserMessage("test user")
        ));

        String expected = """
                Hi! I am a dummy AI provider, I am made to test and debug the AI features.

                I have this system message:
                test system

                And I received this user message:
                test user""";

        assertEquals(expected, response.aiMessage().text());
    }

    @Test
    void createDebugChatModelFromPreferences() {
        // [utest->req~ai.llms.providers.debug~1]
        AiPreferences preferences = AiPreferences.getDefault();
        preferences.setCustomizeExpertSettings(true);
        preferences.setEnableAiDebugProvider(true);

        ChatModel chatModel = ChatModelFactory.create(preferences);
        assertNotNull(chatModel);
        assertEquals(AiProvider.DEBUG, chatModel.getAiProvider());
        assertEquals("debug", chatModel.getName());
    }

    @Test
    void debugProviderIgnoredWhenExpertSettingsDisabled() {
        // [utest->req~ai.llms.providers.debug~1]
        AiPreferences preferences = AiPreferences.getDefault();
        preferences.setCustomizeExpertSettings(false);
        preferences.setEnableAiDebugProvider(true);

        ChatModel chatModel = ChatModelFactory.create(preferences);
        assertNotNull(chatModel);
        assertEquals(AiProvider.OPEN_AI, chatModel.getAiProvider());
    }

    // [utest->req~ai.llms.base-url-redacted~1]
    @Test
    @Timeout(30)
    void connectionFailureNamesBaseUrlAndReasonForOpenAi() {
        String baseUrl = "http://user:secret@does-not-exist.invalid/v1/";
        ChatModel model = ChatModelFactory.create(AiProvider.OPEN_AI, "gpt-4o", "key", 0.7, baseUrl, 4096, TokenEstimatorKind.AVERAGE);
        UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
        assertEquals("Could not connect to http://does-not-exist.invalid/v1/.\n\nUnresolvedAddressException", exception.getMessage());
    }

    // [utest->req~ai.llms.base-url-redacted~1]
    @Test
    @Timeout(30)
    void connectionFailureNamesBaseUrlAndReasonForAnthropic() {
        String baseUrl = "http://user:secret@does-not-exist.invalid/v1/";
        ChatModel model = ChatModelFactory.create(AiProvider.ANTHROPIC, "claude-sonnet-4-6", "key", 0.7, baseUrl, 4096, TokenEstimatorKind.AVERAGE);
        UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
        assertEquals("Could not connect to http://does-not-exist.invalid/v1/.\n\nUnresolvedAddressException", exception.getMessage());
    }

    @Test
    @Timeout(30)
    void createWithSupplierDefersApiKeyLookupUntilChat() {
        AtomicInteger keyLookups = new AtomicInteger();

        ChatModel chatModel = ChatModelFactory.create(
                AiProvider.OPEN_AI,
                "gpt-4o-mini",
                () -> {
                    keyLookups.incrementAndGet();
                    return "test-api-key";
                },
                0.0,
                "http://does-not-exist.invalid/v1/",
                4096,
                TokenEstimatorKind.AVERAGE
        );
        assertEquals(AiProvider.OPEN_AI, chatModel.getAiProvider());
        assertEquals("gpt-4o-mini", chatModel.getName());
        assertEquals(4096, chatModel.getContextWindowSize());
        assertNotNull(chatModel.getTokenizer());
        assertEquals(0, keyLookups.get());

        assertThrows(UncheckedIOException.class, () -> chatModel.chat(List.of(UserMessage.from("Hello"))));
        assertEquals(1, keyLookups.get());

        // Subsequent chat calls reuse the constructed delegate without re-reading the key
        assertThrows(UncheckedIOException.class, () -> chatModel.chat(List.of(UserMessage.from("Hello again"))));
        assertEquals(1, keyLookups.get());
    }

    @Test
    void createWithAiPreferencesDoesNotReadKeyringUpfront() {
        AiPreferences aiPreferences = mock(AiPreferences.class);
        when(aiPreferences.getEnableAiDebugProvider()).thenReturn(false);
        when(aiPreferences.getAiProvider()).thenReturn(AiProvider.OPEN_AI);
        when(aiPreferences.getSelectedChatModel()).thenReturn("gpt-4o-mini");
        when(aiPreferences.getTemperature()).thenReturn(0.0);
        when(aiPreferences.getSelectedApiBaseUrl()).thenReturn("http://does-not-exist.invalid/v1/");
        when(aiPreferences.getContextWindowSize()).thenReturn(4096);
        when(aiPreferences.getTokenEstimatorKind()).thenReturn(TokenEstimatorKind.AVERAGE);

        ChatModel chatModel = ChatModelFactory.create(aiPreferences);
        assertEquals(AiProvider.OPEN_AI, chatModel.getAiProvider());
        verify(aiPreferences, never()).getApiKeyForAiProvider(any());
    }
}

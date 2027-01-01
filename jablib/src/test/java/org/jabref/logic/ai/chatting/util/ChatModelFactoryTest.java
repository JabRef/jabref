package org.jabref.logic.ai.chatting.util;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.beans.binding.ObjectBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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
    @EnumSource(LlmProviderType.class)
    void createDoesNotThrow(LlmProviderType provider) {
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
                LlmProviderType.DEBUG,
                "debug",
                "",
                0.7,
                "",
                128000,
                TokenEstimatorKind.WORDS
        );
        assertNotNull(chatModel);
        assertEquals(LlmProviderType.DEBUG, chatModel.getLlmProviderType());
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
    void createDebugChatModelFromProviderAndAgent() {
        // [utest->req~ai.llms.providers.debug~1]
        LlmProvider provider = new LlmProvider("Debug", LlmProviderType.DEBUG, LlmProviderType.DEBUG.getApiUrl());
        AiAgent agent = new AiAgent("Debug Agent", provider.id(), "debug", "", null, 4096, 5, 0.5);

        ChatModel chatModel = ChatModelFactory.create(provider, agent, "", TokenEstimatorKind.AVERAGE);
        assertNotNull(chatModel);
        assertEquals(LlmProviderType.DEBUG, chatModel.getLlmProviderType());
        assertEquals("debug", chatModel.getName());
    }

    @Test
    void createBindingReusesChatModelAndUpdatesOnAgentOrProviderChanges() {
        AiPreferences preferences = AiPreferences.getDefault();
        LlmProvider provider = new LlmProvider("prov-1", "OpenAI", LlmProviderType.OPEN_AI, LlmProviderType.OPEN_AI.getApiUrl());
        preferences.setProviders(List.of(provider));
        preferences.setApiKeyForProvider(provider.id(), "key-1");

        AiAgent agentA = new AiAgent("ag-1", "Agent A", provider.id(), "gpt-4o", "prompt", 0.7, 4096, 5, 0.5);
        AiAgent agentB = new AiAgent("ag-2", "Agent B", provider.id(), "gpt-4o-mini", "prompt", 0.3, 8192, 5, 0.5);

        ObjectProperty<@Nullable AiAgent> selectedAgent = new SimpleObjectProperty<>();
        ObjectBinding<@Nullable ChatModel> binding = ChatModelFactory.createBinding(preferences, selectedAgent);
        assertNull(binding.get());

        selectedAgent.set(agentA);
        ChatModel firstModel = binding.get();
        assertNotNull(firstModel);
        assertEquals("gpt-4o", firstModel.getName());
        assertSame(firstModel, binding.get());

        // Changing API key invalidates and recreates the bound ChatModel
        preferences.setApiKeyForProvider(provider.id(), "key-2");
        ChatModel modelAfterKeyChange = binding.get();
        assertNotNull(modelAfterKeyChange);
        assertNotSame(firstModel, modelAfterKeyChange);

        // Switching agent updates the bound ChatModel
        selectedAgent.set(agentB);
        ChatModel secondModel = binding.get();
        assertNotNull(secondModel);
        assertEquals("gpt-4o-mini", secondModel.getName());
    }

    // [utest->req~ai.llms.base-url-redacted~1]
    @Test
    @Timeout(30)
    void connectionFailureNamesBaseUrlAndReasonForOpenAi() {
        String baseUrl = "http://user:secret@does-not-exist.invalid/v1/";
        ChatModel model = ChatModelFactory.create(LlmProviderType.OPEN_AI, "gpt-4o", "key", 0.7, baseUrl, 4096, TokenEstimatorKind.AVERAGE);
        UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
        assertEquals("Could not connect to http://does-not-exist.invalid/v1/.\n\nUnresolvedAddressException", exception.getMessage());
    }

    // [utest->req~ai.llms.base-url-redacted~1]
    @Test
    @Timeout(30)
    void connectionFailureNamesBaseUrlAndReasonForAnthropic() {
        String baseUrl = "http://user:secret@does-not-exist.invalid/v1/";
        ChatModel model = ChatModelFactory.create(LlmProviderType.ANTHROPIC, "claude-sonnet-4-6", "key", 0.7, baseUrl, 4096, TokenEstimatorKind.AVERAGE);
        UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
        assertEquals("Could not connect to http://does-not-exist.invalid/v1/.\n\nUnresolvedAddressException", exception.getMessage());
    }

    @Test
    @Timeout(30)
    void createWithSupplierDefersApiKeyLookupUntilChat() {
        AtomicInteger keyLookups = new AtomicInteger();

        ChatModel chatModel = ChatModelFactory.create(
                LlmProviderType.OPEN_AI,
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
        assertEquals(LlmProviderType.OPEN_AI, chatModel.getLlmProviderType());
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
        LlmProvider provider = new LlmProvider("prov-1", "OpenAI", LlmProviderType.OPEN_AI, "http://does-not-exist.invalid/v1/");
        AiAgent agent = new AiAgent("ag-1", "Agent", "prov-1", "gpt-4o-mini", "prompt", 0.0, 4096, 5, 0.3);
        when(aiPreferences.getProvider("prov-1")).thenReturn(Optional.of(provider));
        when(aiPreferences.getTokenEstimatorKind()).thenReturn(TokenEstimatorKind.AVERAGE);

        ChatModel chatModel = ChatModelFactory.create(aiPreferences, agent).orElseThrow();
        assertEquals(LlmProviderType.OPEN_AI, chatModel.getLlmProviderType());
        verify(aiPreferences, never()).getApiKeyForProvider(any());
    }
}

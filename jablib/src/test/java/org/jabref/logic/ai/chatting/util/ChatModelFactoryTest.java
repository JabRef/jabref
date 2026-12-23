package org.jabref.logic.ai.chatting.util;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.model.ai.llm.AiProvider;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import kong.unirest.core.json.JSONObject;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@NullMarked
class ChatModelFactoryTest {

    /// Building a model must not fail on module-path service loading (e.g., a missing `uses` for Mistral AI's builder factory)
    @ParameterizedTest
    @EnumSource(AiProvider.class)
    void createDoesNotThrow(AiProvider provider) {
        try (ChatModel model = ChatModelFactory.create(provider, "model", "key", 0.7, provider.getApiUrl(), 4096, TokenEstimatorKind.AVERAGE)) {
            assertEquals("model", model.getName());
        }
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
        try (ChatModel chatModel = ChatModelFactory.create(
                AiProvider.DEBUG,
                "debug",
                "",
                0.7,
                "",
                128000,
                TokenEstimatorKind.WORDS
        )) {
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
    }

    @Test
    void createDebugChatModelFromPreferences() {
        // [utest->req~ai.llms.providers.debug~1]
        AiPreferences preferences = AiPreferences.getDefault();
        preferences.setCustomizeExpertSettings(true);
        preferences.setEnableAiDebugProvider(true);

        try (ChatModel chatModel = ChatModelFactory.create(preferences)) {
            assertNotNull(chatModel);
            assertEquals(AiProvider.DEBUG, chatModel.getAiProvider());
            assertEquals("debug", chatModel.getName());
        }
    }

    @Test
    void debugProviderIgnoredWhenExpertSettingsDisabled() {
        // [utest->req~ai.llms.providers.debug~1]
        AiPreferences preferences = AiPreferences.getDefault();
        preferences.setCustomizeExpertSettings(false);
        preferences.setEnableAiDebugProvider(true);

        try (ChatModel chatModel = ChatModelFactory.create(preferences)) {
            assertNotNull(chatModel);
            assertEquals(AiProvider.OPEN_AI, chatModel.getAiProvider());
        }
    }

    // [utest->req~ai.llms.base-url-redacted~1]
    @Test
    @Timeout(30)
    void connectionFailureNamesBaseUrlAndReasonForOpenAi() {
        String baseUrl = "http://user:secret@does-not-exist.invalid/v1/";
        try (ChatModel model = ChatModelFactory.create(AiProvider.OPEN_AI, "gpt-4o", "key", 0.7, baseUrl, 4096, TokenEstimatorKind.AVERAGE)) {
            UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
            assertEquals("Could not connect to http://does-not-exist.invalid/v1/.\n\nUnresolvedAddressException", exception.getMessage());
        }
    }

    // [utest->req~ai.llms.base-url-redacted~1]
    @Test
    @Timeout(30)
    void connectionFailureNamesBaseUrlAndReasonForAnthropic() {
        String baseUrl = "http://user:secret@does-not-exist.invalid/v1/";
        try (ChatModel model = ChatModelFactory.create(AiProvider.ANTHROPIC, "claude-sonnet-4-6", "key", 0.7, baseUrl, 4096, TokenEstimatorKind.AVERAGE)) {
            UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
            assertEquals("Could not connect to http://does-not-exist.invalid/v1/.\n\nUnresolvedAddressException", exception.getMessage());
        }
    }

    @Test
    void anthropicRetriesWithoutTemperatureWhenDeprecated() throws IOException {
        List<JSONObject> receivedBodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            JSONObject body = new JSONObject(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            receivedBodies.add(body);

            if (body.has("temperature")) {
                byte[] errorBytes = """
                        {
                          "type": "error",
                          "error": {
                            "type": "invalid_request_error",
                            "message": "`temperature` is deprecated for this model."
                          }
                        }
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(400, errorBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(errorBytes);
                }
            } else {
                byte[] okBytes = """
                        {
                          "id": "msg_1",
                          "type": "message",
                          "role": "assistant",
                          "model": "claude-sonnet-5",
                          "content": [
                            {
                              "type": "text",
                              "text": "OK"
                            }
                          ],
                          "stop_reason": "end_turn",
                          "usage": {
                            "input_tokens": 5,
                            "output_tokens": 2
                          }
                        }
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, okBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(okBytes);
                }
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            try (ChatModel model = ChatModelFactory.create(AiProvider.ANTHROPIC, "claude-sonnet-5", "test-key", 0.7, baseUrl, 200000, TokenEstimatorKind.AVERAGE)) {
                model.chat(List.of(UserMessage.from("hi")));
                ChatResponse secondResponse = model.chat(List.of(UserMessage.from("hi again")));
                assertEquals("OK", secondResponse.aiMessage().text());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void anthropicCachesTemperatureUnsupportedAfterFallback() throws IOException {
        List<JSONObject> receivedBodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            JSONObject body = new JSONObject(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            receivedBodies.add(body);

            if (body.has("temperature")) {
                byte[] errorBytes = """
                        {
                          "type": "error",
                          "error": {
                            "type": "invalid_request_error",
                            "message": "`temperature` is deprecated for this model."
                          }
                        }
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(400, errorBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(errorBytes);
                }
            } else {
                byte[] okBytes = """
                        {
                          "id": "msg_1",
                          "type": "message",
                          "role": "assistant",
                          "model": "claude-sonnet-5",
                          "content": [
                            {
                              "type": "text",
                              "text": "OK"
                            }
                          ],
                          "stop_reason": "end_turn",
                          "usage": {
                            "input_tokens": 5,
                            "output_tokens": 2
                          }
                        }
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, okBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(okBytes);
                }
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            try (ChatModel model = ChatModelFactory.create(AiProvider.ANTHROPIC, "claude-sonnet-5", "test-key", 0.7, baseUrl, 200000, TokenEstimatorKind.AVERAGE)) {
                model.chat(List.of(UserMessage.from("hi")));
                model.chat(List.of(UserMessage.from("hi again")));
            }
            assertFalse(receivedBodies.get(2).has("temperature"));
        } finally {
            server.stop(0);
        }
    }
}

package org.jabref.logic.ai.chatting;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;
import kong.unirest.core.json.JSONArray;
import kong.unirest.core.json.JSONObject;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@NullMarked
class AnthropicChatLanguageModelTest {

    // [utest->req~ai.llms.base-url-redacted~1]
    @Test
    @Timeout(30)
    void connectionFailureNamesBaseUrlAndReason() {
        // ".invalid" never resolves (RFC 6761), so no server or port is involved
        String baseUrl = "http://user:secret@does-not-exist.invalid/v1/";
        AnthropicChatLanguageModel model = new AnthropicChatLanguageModel("key", "claude-sonnet-4-6", 0.7, baseUrl, HttpClient.newHttpClient());

        UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> model.chat(List.of(UserMessage.from("hi"))));

        assertEquals("Could not connect to http://does-not-exist.invalid/v1/.\n\nUnresolvedAddressException", exception.getMessage());
    }

    @Test
    void chatSendsExpectedRequestAndParsesResponse() throws IOException {
        AtomicReference<String> requestPath = new AtomicReference<>();
        AtomicReference<String> apiKeyHeader = new AtomicReference<>();
        AtomicReference<String> versionHeader = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            apiKeyHeader.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            versionHeader.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

            String responseJson = """
                    {
                      "content": [
                        {
                          "type": "text",
                          "text": "Hello from Claude!"
                        }
                      ],
                      "stop_reason": "end_turn",
                      "usage": {
                        "input_tokens": 15,
                        "output_tokens": 6
                      }
                    }
                    """;
            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
            AnthropicChatLanguageModel model = new AnthropicChatLanguageModel("test-key", "claude-sonnet-4-6", 0.5, baseUrl, HttpClient.newHttpClient());

            ChatResponse response = model.chat(List.of(
                    SystemMessage.from("Be concise."),
                    UserMessage.from("Hello"),
                    AiMessage.from("Hi!"),
                    UserMessage.from("How are you?")
            ));

            assertEquals("/v1/messages", requestPath.get());
            assertEquals("test-key", apiKeyHeader.get());
            assertEquals("2023-06-01", versionHeader.get());

            JSONObject sentJson = new JSONObject(requestBody.get());
            assertEquals("claude-sonnet-4-6", sentJson.getString("model"));
            assertEquals(4096, sentJson.getInt("max_tokens"));
            assertEquals("Be concise.", sentJson.getString("system"));
            assertFalse(sentJson.has("temperature"));
            JSONArray sentMessages = sentJson.getJSONArray("messages");
            assertEquals(3, sentMessages.length());
            assertEquals("user", sentMessages.getJSONObject(0).getString("role"));
            assertEquals("Hello", sentMessages.getJSONObject(0).getString("content"));
            assertEquals("assistant", sentMessages.getJSONObject(1).getString("role"));
            assertEquals("Hi!", sentMessages.getJSONObject(1).getString("content"));
            assertEquals("user", sentMessages.getJSONObject(2).getString("role"));
            assertEquals("How are you?", sentMessages.getJSONObject(2).getString("content"));

            assertEquals("Hello from Claude!", response.aiMessage().text());
            assertEquals(new TokenUsage(15, 6), response.tokenUsage());
            assertEquals(FinishReason.STOP, response.finishReason());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void chatThrowsOnHttpErrorStatus() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            byte[] bytes = "{\"error\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            AnthropicChatLanguageModel model = new AnthropicChatLanguageModel("bad-key", "claude-sonnet-4-6", 0.7, baseUrl, HttpClient.newHttpClient());

            RuntimeException exception = assertThrows(RuntimeException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
            assertEquals("Anthropic API returned status code 401: {\"error\":\"unauthorized\"}", exception.getMessage());
        } finally {
            server.stop(0);
        }
    }
}

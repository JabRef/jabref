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

    private static final String SAMPLE_RESPONSE_JSON = """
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
    void chatRequestsMessagesPath() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals("/v1/messages", exchange.path());
    }

    @Test
    void chatSendsApiKeyHeader() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals("test-key", exchange.apiKeyHeader());
    }

    @Test
    void chatSendsAnthropicVersionHeader() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals("2023-06-01", exchange.versionHeader());
    }

    @Test
    void chatSendsModelInRequestBody() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals("claude-sonnet-4-6", new JSONObject(exchange.requestBody()).getString("model"));
    }

    @Test
    void chatSendsMaxTokensInRequestBody() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals(4096, new JSONObject(exchange.requestBody()).getInt("max_tokens"));
    }

    @Test
    void chatSendsSystemPromptInRequestBody() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals("Be concise. Make no mistakes.", new JSONObject(exchange.requestBody()).getString("system"));
    }

    @Test
    void chatOmitsTemperatureInRequestBody() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertFalse(new JSONObject(exchange.requestBody()).has("temperature"));
    }

    @Test
    void chatSendsMessagesInRequestBody() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        JSONArray expectedMessages = new JSONArray()
                .put(new JSONObject().put("role", "user").put("content", "Hello"))
                .put(new JSONObject().put("role", "assistant").put("content", "Hi!"))
                .put(new JSONObject().put("role", "user").put("content", "How are you?"));

        JSONArray sentMessages = new JSONObject(exchange.requestBody()).getJSONArray("messages");
        assertEquals(expectedMessages.toString(), sentMessages.toString());
    }

    @Test
    void chatParsesAssistantContent() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals("Hello from Claude!", exchange.response().aiMessage().text());
    }

    @Test
    void chatParsesTokenUsage() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals(new TokenUsage(15, 6), exchange.response().tokenUsage());
    }

    @Test
    void chatParsesFinishReason() throws IOException {
        CapturedExchange exchange = executeSampleChat();
        assertEquals(FinishReason.STOP, exchange.response().finishReason());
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

    @Test
    void chatRedactsApiKeyInErrorResponse() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            byte[] bytes = "{\"error\":\"invalid key sk-ant-secret\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            AnthropicChatLanguageModel model = new AnthropicChatLanguageModel("sk-ant-secret", "claude-sonnet-4-6", 0.7, baseUrl, HttpClient.newHttpClient());

            RuntimeException exception = assertThrows(RuntimeException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
            assertEquals("Anthropic API returned status code 401: {\"error\":\"invalid key ***\"}", exception.getMessage());
        } finally {
            server.stop(0);
        }
    }

    private static CapturedExchange executeSampleChat() throws IOException {
        AtomicReference<String> requestPath = new AtomicReference<>("");
        AtomicReference<String> apiKeyHeader = new AtomicReference<>("");
        AtomicReference<String> versionHeader = new AtomicReference<>("");
        AtomicReference<String> requestBody = new AtomicReference<>("");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            String apiKey = exchange.getRequestHeaders().getFirst("x-api-key");
            apiKeyHeader.set(apiKey == null ? "" : apiKey);
            String version = exchange.getRequestHeaders().getFirst("anthropic-version");
            versionHeader.set(version == null ? "" : version);
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

            byte[] bytes = SAMPLE_RESPONSE_JSON.getBytes(StandardCharsets.UTF_8);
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
                    SystemMessage.from("Be concise. Make no mistakes."),
                    UserMessage.from("Hello"),
                    AiMessage.from("Hi!"),
                    UserMessage.from("How are you?")
            ));
            return new CapturedExchange(requestPath.get(), apiKeyHeader.get(), versionHeader.get(), requestBody.get(), response);
        } finally {
            server.stop(0);
        }
    }

    private record CapturedExchange(String path, String apiKeyHeader, String versionHeader, String requestBody, ChatResponse response) {
    }
}

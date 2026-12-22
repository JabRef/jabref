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
import dev.langchain4j.data.message.ToolExecutionResultMessage;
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
import static org.junit.jupiter.api.Assertions.assertThrows;

@NullMarked
class OpenAiChatLanguageModelTest {

    private static final String SAMPLE_RESPONSE_JSON = """
            {
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": "Hello back!"
                  },
                  "finish_reason": "stop"
                }
              ],
              "usage": {
                "prompt_tokens": 12,
                "completion_tokens": 4
              }
            }
            """;

    // [utest->req~ai.llms.base-url-redacted~1]
    @Test
    @Timeout(30)
    void connectionFailureNamesBaseUrlAndReason() {
        // ".invalid" never resolves (RFC 6761), so no server or port is involved
        String baseUrl = "http://user:secret@does-not-exist.invalid/v1/";
        OpenAiChatLanguageModel model = new OpenAiChatLanguageModel("key", "model", 0.7, baseUrl, HttpClient.newHttpClient());

        UncheckedIOException exception = assertThrows(UncheckedIOException.class, () -> model.chat(List.of(UserMessage.from("hi"))));

        assertEquals("Could not connect to http://does-not-exist.invalid/v1/.\n\nUnresolvedAddressException", exception.getMessage());
    }

    @Test
    void chatRequestsChatCompletionsPath() throws IOException {
        CapturedExchange exchange = executeSampleChat(SAMPLE_RESPONSE_JSON);
        assertEquals("/v1/chat/completions", exchange.path());
    }

    @Test
    void chatSendsBearerAuthorizationHeader() throws IOException {
        CapturedExchange exchange = executeSampleChat(SAMPLE_RESPONSE_JSON);
        assertEquals("Bearer test-key", exchange.authHeader());
    }

    @Test
    void chatSendsModelAndParametersInRequestBody() throws IOException {
        CapturedExchange exchange = executeSampleChat(SAMPLE_RESPONSE_JSON);
        JSONObject sentJson = new JSONObject(exchange.requestBody());
        assertEquals("gpt-4o", sentJson.getString("model"));
    }

    @Test
    void chatSendsTemperatureInRequestBody() throws IOException {
        CapturedExchange exchange = executeSampleChat(SAMPLE_RESPONSE_JSON);
        JSONObject sentJson = new JSONObject(exchange.requestBody());
        assertEquals(0.5, sentJson.getDouble("temperature"));
    }

    @Test
    void chatSendsMessagesInRequestBody() throws IOException {
        CapturedExchange exchange = executeSampleChat(SAMPLE_RESPONSE_JSON);
        JSONArray expectedMessages = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", "Be concise. Make no mistakes."))
                .put(new JSONObject().put("role", "user").put("content", "Hello"))
                .put(new JSONObject().put("role", "assistant").put("content", "Hi!"))
                .put(new JSONObject().put("role", "tool").put("tool_call_id", "call-1").put("content", "result"));

        JSONArray sentMessages = new JSONObject(exchange.requestBody()).getJSONArray("messages");
        assertEquals(expectedMessages.toString(), sentMessages.toString());
    }

    @Test
    void chatParsesAssistantContent() throws IOException {
        CapturedExchange exchange = executeSampleChat(SAMPLE_RESPONSE_JSON);
        assertEquals("Hello back!", exchange.response().aiMessage().text());
    }

    @Test
    void chatParsesTokenUsage() throws IOException {
        CapturedExchange exchange = executeSampleChat(SAMPLE_RESPONSE_JSON);
        assertEquals(new TokenUsage(12, 4), exchange.response().tokenUsage());
    }

    @Test
    void chatParsesFinishReason() throws IOException {
        CapturedExchange exchange = executeSampleChat(SAMPLE_RESPONSE_JSON);
        assertEquals(FinishReason.STOP, exchange.response().finishReason());
    }

    @Test
    void chatDefaultsTokenUsageWhenMissing() throws IOException {
        String responseJson = """
                {
                  "choices": [
                    {
                      "message": {
                        "role": "assistant",
                        "content": "Done"
                      }
                    }
                  ]
                }
                """;
        CapturedExchange exchange = executeSampleChat(responseJson);
        assertEquals(new TokenUsage(0, 0), exchange.response().tokenUsage());
    }

    @Test
    void chatDefaultsFinishReasonWhenMissing() throws IOException {
        String responseJson = """
                {
                  "choices": [
                    {
                      "message": {
                        "role": "assistant",
                        "content": "Done"
                      }
                    }
                  ]
                }
                """;
        CapturedExchange exchange = executeSampleChat(responseJson);
        assertEquals(FinishReason.OTHER, exchange.response().finishReason());
    }

    @Test
    void chatThrowsOnHttpErrorStatus() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] bytes = "{\"error\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            OpenAiChatLanguageModel model = new OpenAiChatLanguageModel("bad-key", "model", 0.7, baseUrl, HttpClient.newHttpClient());

            RuntimeException exception = assertThrows(RuntimeException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
            assertEquals("OpenAI API returned status code 401: {\"error\":\"unauthorized\"}", exception.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void chatRedactsApiKeyInErrorResponse() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] bytes = "{\"error\":\"invalid key sk-secret-123\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            OpenAiChatLanguageModel model = new OpenAiChatLanguageModel("sk-secret-123", "model", 0.7, baseUrl, HttpClient.newHttpClient());

            RuntimeException exception = assertThrows(RuntimeException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
            assertEquals("OpenAI API returned status code 401: {\"error\":\"invalid key ***\"}", exception.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void chatThrowsOnEmptyChoices() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] bytes = "{\"choices\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            OpenAiChatLanguageModel model = new OpenAiChatLanguageModel("test-key", "model", 0.7, baseUrl, HttpClient.newHttpClient());

            RuntimeException exception = assertThrows(RuntimeException.class, () -> model.chat(List.of(UserMessage.from("hi"))));
            assertEquals("OpenAI returned no chat completion", exception.getMessage());
        } finally {
            server.stop(0);
        }
    }

    private static CapturedExchange executeSampleChat(String responseJson) throws IOException {
        AtomicReference<String> requestPath = new AtomicReference<>("");
        AtomicReference<String> authHeader = new AtomicReference<>("");
        AtomicReference<String> requestBody = new AtomicReference<>("");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            String header = exchange.getRequestHeaders().getFirst("Authorization");
            authHeader.set(header == null ? "" : header);
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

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
            OpenAiChatLanguageModel model = new OpenAiChatLanguageModel("test-key", "gpt-4o", 0.5, baseUrl, HttpClient.newHttpClient());

            ChatResponse response = model.chat(List.of(
                    SystemMessage.from("Be concise. Make no mistakes."),
                    UserMessage.from("Hello"),
                    AiMessage.from("Hi!"),
                    ToolExecutionResultMessage.from("call-1", "search", "result")
            ));
            return new CapturedExchange(requestPath.get(), authHeader.get(), requestBody.get(), response);
        } finally {
            server.stop(0);
        }
    }

    private record CapturedExchange(String path, String authHeader, String requestBody, ChatResponse response) {
    }
}

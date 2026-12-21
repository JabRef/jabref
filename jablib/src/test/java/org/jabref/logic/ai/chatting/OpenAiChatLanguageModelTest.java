package org.jabref.logic.ai.chatting;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@NullMarked
class OpenAiChatLanguageModelTest {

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
    void chatSendsExpectedRequestAndParsesResponse() throws IOException {
        AtomicReference<String> requestPath = new AtomicReference<>();
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> anthropicVersionHeader = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            anthropicVersionHeader.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

            String responseJson = """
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
                    SystemMessage.from("Be concise."),
                    UserMessage.from("Hello"),
                    AiMessage.from("Hi!"),
                    ToolExecutionResultMessage.from("call-1", "search", "result")
            ));

            assertEquals("/v1/chat/completions", requestPath.get());
            assertEquals("Bearer test-key", authHeader.get());
            assertEquals("2023-06-01", anthropicVersionHeader.get());

            JSONObject sentJson = new JSONObject(requestBody.get());
            assertEquals("gpt-4o", sentJson.getString("model"));
            assertEquals(0.5, sentJson.getDouble("temperature"));
            assertEquals(1, sentJson.getInt("n"));
            JSONArray sentMessages = sentJson.getJSONArray("messages");
            assertEquals(4, sentMessages.length());
            assertEquals("system", sentMessages.getJSONObject(0).getString("role"));
            assertEquals("Be concise.", sentMessages.getJSONObject(0).getString("content"));
            assertEquals("user", sentMessages.getJSONObject(1).getString("role"));
            assertEquals("Hello", sentMessages.getJSONObject(1).getString("content"));
            assertEquals("assistant", sentMessages.getJSONObject(2).getString("role"));
            assertEquals("Hi!", sentMessages.getJSONObject(2).getString("content"));
            assertEquals("tool", sentMessages.getJSONObject(3).getString("role"));
            assertEquals("call-1", sentMessages.getJSONObject(3).getString("tool_call_id"));
            assertEquals("result", sentMessages.getJSONObject(3).getString("content"));

            assertEquals("Hello back!", response.aiMessage().text());
            assertEquals(new TokenUsage(12, 4), response.tokenUsage());
            assertEquals(FinishReason.STOP, response.finishReason());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void chatHandlesMissingUsageAndFinishReason() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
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
            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            OpenAiChatLanguageModel model = new OpenAiChatLanguageModel("test-key", "model", 0.7, baseUrl, HttpClient.newHttpClient());

            ChatResponse response = model.chat(List.of(UserMessage.from("hi")));

            assertEquals("Done", response.aiMessage().text());
            assertEquals(new TokenUsage(0, 0), response.tokenUsage());
            assertEquals(FinishReason.OTHER, response.finishReason());
        } finally {
            server.stop(0);
        }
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

    @Test
    void chatRetriesWithoutTemperatureWhenDeprecated() throws IOException {
        List<JSONObject> receivedBodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            JSONObject body = new JSONObject(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            receivedBodies.add(body);

            if (body.has("temperature")) {
                byte[] errorBytes = """
                        {
                          "error": {
                            "code": "invalid_request_error",
                            "message": "`temperature` is deprecated for this model.",
                            "type": "invalid_request_error",
                            "param": null
                          }
                        }
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(400, errorBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(errorBytes);
                }
            } else {
                byte[] okBytes = """
                        {
                          "choices": [
                            {
                              "message": {
                                "role": "assistant",
                                "content": "OK"
                              },
                              "finish_reason": "stop"
                            }
                          ]
                        }
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, okBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(okBytes);
                }
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            OpenAiChatLanguageModel model = new OpenAiChatLanguageModel("test-key", "claude-sonnet-5", 0.7, baseUrl, HttpClient.newHttpClient());

            ChatResponse firstResponse = model.chat(List.of(UserMessage.from("hi")));
            assertEquals("OK", firstResponse.aiMessage().text());

            ChatResponse secondResponse = model.chat(List.of(UserMessage.from("hi again")));
            assertEquals("OK", secondResponse.aiMessage().text());

            assertEquals(3, receivedBodies.size());
            assertEquals(0.7, receivedBodies.get(0).getDouble("temperature"));
            assertFalse(receivedBodies.get(1).has("temperature"));
            assertFalse(receivedBodies.get(2).has("temperature"));
        } finally {
            server.stop(0);
        }
    }
}

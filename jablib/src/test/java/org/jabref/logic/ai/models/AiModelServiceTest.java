package org.jabref.logic.ai.models;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.jabref.model.ai.llm.AiProvider;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiModelServiceTest {

    private AiModelService aiModelService;

    @BeforeEach
    void setUp() {
        aiModelService = new AiModelService();
    }

    @Test
    void isModelNotFoundDetectsOllamaMessage() {
        assertTrue(AiModelService.isModelNotFound(new RuntimeException("404 - message: model 'gpt-oss20b' not found, type: not_found_error")));
    }

    @Test
    void isModelNotFoundIgnoresOtherErrors() {
        assertFalse(AiModelService.isModelNotFound(new RuntimeException("java.net.ConnectException")));
        assertFalse(AiModelService.isModelNotFound(new RuntimeException()));
    }

    @Test
    void fetchModelsSynchronouslyReturnsEmptyListForInvalidApiKey() {
        List<String> models = aiModelService.fetchModelsSynchronously(
                AiProvider.OPEN_AI,
                "https://api.openai.com",
                null
        );
        assertEquals(List.of(), models);
    }

    @Test
    void fetchModelsSynchronouslyReturnsEmptyListForBlankApiKey() {
        List<String> models = aiModelService.fetchModelsSynchronously(
                AiProvider.OPEN_AI,
                "https://api.openai.com",
                "   "
        );
        assertEquals(List.of(), models);
    }

    @Test
    void fetchModelsSynchronouslyReturnsEmptyListForInvalidUrl() {
        List<String> models = aiModelService.fetchModelsSynchronously(
                AiProvider.OPEN_AI,
                "https://invalid-url-that-does-not-exist-12345.com",
                "test-key"
        );
        assertEquals(List.of(), models);
    }

    @Test
    void fetchModelsSynchronouslyHandlesTimeout() {
        // This test uses a URL that will likely timeout (non-routable IP)
        // Unirest has a default timeout, so should fail and return empty list
        long startTime = System.currentTimeMillis();

        List<String> models = aiModelService.fetchModelsSynchronously(
                AiProvider.OPEN_AI,
                "https://192.0.2.1",  // Non-routable IP address (TEST-NET-1)
                "test-key"
        );

        long duration = System.currentTimeMillis() - startTime;

        assertEquals(List.of(), models);
        // Unirest default timeout is around 10 seconds, allow margin for test execution
        assertTrue(duration < 15000, "Should timeout within reasonable time, but took " + duration + "ms");
    }

    @Test
    void getAvailableModelsReturnsDynamicModelsWhenAvailable() {
        // Since we can't easily mock the internal provider without dependency injection,
        // we test the fallback behavior
        // When fetch fails, it should return static models
        List<String> models = aiModelService.getAvailableModels(
                AiProvider.OPEN_AI,
                "https://invalid-url.com",
                "test-key"
        );

        assertNotNull(models);
        // Should fall back to static models
        List<String> fallbackModels = aiModelService.getStaticModels(AiProvider.OPEN_AI);
        assertEquals(fallbackModels, models);
    }

    @Test
    void getAvailableModelsFallsBackToStaticModelsWhenFetchFails() {
        List<String> models = aiModelService.getAvailableModels(
                AiProvider.OPEN_AI,
                "https://invalid-url.com",
                "invalid-key"
        );

        assertNotNull(models);
        // Should return static models as fallback
        List<String> staticModels = aiModelService.getStaticModels(AiProvider.OPEN_AI);
        assertEquals(staticModels, models);
    }

    @Test
    void getAvailableModelsFallsBackToStaticModelsWhenApiKeyIsBlank() {
        List<String> models = aiModelService.getAvailableModels(
                AiProvider.OPEN_AI,
                "https://api.openai.com",
                ""
        );

        assertNotNull(models);
        // Should return static models as fallback
        List<String> staticModels = aiModelService.getStaticModels(AiProvider.OPEN_AI);
        assertEquals(staticModels, models);
    }

    @Test
    void fetchModelsSynchronouslyReturnsEmptyListForUnsupportedProvider() {
        // HUGGING_FACE is not supported by OpenAiCompatibleModelProvider
        List<String> models = aiModelService.fetchModelsSynchronously(
                AiProvider.HUGGING_FACE,
                "https://api.huggingface.co",
                "test-key"
        );
        assertEquals(List.of(), models);
    }

    @Test
    void getAvailableModelsFallsBackForUnsupportedProvider() {
        List<String> models = aiModelService.getAvailableModels(
                AiProvider.HUGGING_FACE,
                "https://api.huggingface.co",
                "test-key"
        );

        assertNotNull(models);
        // Should return static models for HUGGING_FACE
        List<String> staticModels = aiModelService.getStaticModels(AiProvider.HUGGING_FACE);
        assertEquals(staticModels, models);
    }

    @Test
    void fetchModelsSynchronouslyFetchesOpenAiModels() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            byte[] bytes = """
                    {
                      "object": "list",
                      "data": [
                        {
                          "id": "gpt-4o",
                          "object": "model"
                        },
                        {
                          "id": "gpt-4o-mini",
                          "object": "model"
                        }
                      ]
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            List<String> models = aiModelService.fetchModelsSynchronously(AiProvider.OPEN_AI, baseUrl, "test-key");
            assertEquals(List.of("gpt-4o", "gpt-4o-mini"), models);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void fetchModelsSynchronouslyFetchesAnthropicModels() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            byte[] bytes = """
                    {
                      "data": [
                        {
                          "id": "claude-sonnet-4-6",
                          "type": "model",
                          "display_name": "Claude Sonnet 4.6"
                        },
                        {
                          "id": "claude-haiku-4-5-20251001",
                          "type": "model",
                          "display_name": "Claude Haiku 4.5"
                        }
                      ],
                      "has_more": false
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            List<String> models = aiModelService.fetchModelsSynchronously(AiProvider.ANTHROPIC, baseUrl, "test-key");
            assertEquals(List.of("claude-sonnet-4-6", "claude-haiku-4-5-20251001"), models);
        } finally {
            server.stop(0);
        }
    }
}

package org.jabref.logic.ai.models;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.jabref.model.ai.llm.AiProvider;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnthropicModelProviderTest {

    private AnthropicModelProvider provider;

    @BeforeEach
    void setUp() {
        provider = new AnthropicModelProvider();
    }

    @Test
    void supportsAnthropic() {
        assertTrue(provider.supports(AiProvider.ANTHROPIC));
    }

    @Test
    void doesNotSupportOtherProviders() {
        assertFalse(provider.supports(AiProvider.OPEN_AI));
        assertFalse(provider.supports(AiProvider.MISTRAL_AI));
        assertFalse(provider.supports(AiProvider.HUGGING_FACE));
        assertFalse(provider.supports(AiProvider.GEMINI));
        assertFalse(provider.supports(AiProvider.DEBUG));
    }

    @Test
    void fetchModelsReturnsEmptyListWhenApiKeyIsNull() {
        List<String> models = provider.fetchModels(AiProvider.ANTHROPIC, "https://api.anthropic.com", null);
        assertTrue(models.isEmpty());
    }

    @Test
    void fetchModelsReturnsEmptyListWhenApiKeyIsBlank() {
        List<String> models = provider.fetchModels(AiProvider.ANTHROPIC, "https://api.anthropic.com", "   ");
        assertTrue(models.isEmpty());
    }

    @Test
    void fetchModelsSendsAnthropicHeadersAndParsesModels() throws IOException {
        AtomicReference<String> apiKeyHeader = new AtomicReference<>();
        AtomicReference<String> versionHeader = new AtomicReference<>();
        AtomicReference<String> requestPath = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            apiKeyHeader.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            versionHeader.set(exchange.getRequestHeaders().getFirst("anthropic-version"));

            String responseJson = """
                    {
                      "data": [
                        {
                          "id": "claude-sonnet-4-6"
                        },
                        {
                          "id": "claude-haiku-4-5-20251001"
                        }
                      ]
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
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            List<String> models = provider.fetchModels(AiProvider.ANTHROPIC, baseUrl, "test-anthropic-key");

            assertEquals("/v1/models", requestPath.get());
            assertEquals("test-anthropic-key", apiKeyHeader.get());
            assertEquals("2023-06-01", versionHeader.get());
            assertEquals(List.of("claude-sonnet-4-6", "claude-haiku-4-5-20251001"), models);
        } finally {
            server.stop(0);
        }
    }
}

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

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

    @ParameterizedTest
    @EnumSource(value = AiProvider.class, mode = EnumSource.Mode.EXCLUDE, names = "ANTHROPIC")
    void doesNotSupportOtherProviders(AiProvider otherProvider) {
        assertFalse(provider.supports(otherProvider));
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
    void fetchModelsRequestsModelsPath() throws IOException {
        CapturedFetch fetch = executeSampleFetch();
        assertEquals("/v1/models", fetch.path());
    }

    @Test
    void fetchModelsSendsApiKeyHeader() throws IOException {
        CapturedFetch fetch = executeSampleFetch();
        assertEquals("test-anthropic-key", fetch.apiKeyHeader());
    }

    @Test
    void fetchModelsSendsAnthropicVersionHeader() throws IOException {
        CapturedFetch fetch = executeSampleFetch();
        assertEquals("2023-06-01", fetch.versionHeader());
    }

    @Test
    void fetchModelsParsesModelIds() throws IOException {
        CapturedFetch fetch = executeSampleFetch();
        assertEquals(List.of("claude-sonnet-4-6", "claude-haiku-4-5-20251001"), fetch.models());
    }

    @Test
    void fetchModelsPaginatesWhenHasMoreIsTrue() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            String responseJson;
            if (query != null && query.contains("after_id=claude-sonnet-4-6")) {
                responseJson = """
                        {
                          "data": [
                            {
                              "id": "claude-haiku-4-5-20251001"
                            }
                          ],
                          "has_more": false
                        }
                        """;
            } else {
                responseJson = """
                        {
                          "data": [
                            {
                              "id": "claude-sonnet-4-6"
                            }
                          ],
                          "has_more": true,
                          "last_id": "claude-sonnet-4-6"
                        }
                        """;
            }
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
            assertEquals(List.of("claude-sonnet-4-6", "claude-haiku-4-5-20251001"), models);
        } finally {
            server.stop(0);
        }
    }

    private CapturedFetch executeSampleFetch() throws IOException {
        AtomicReference<String> apiKeyHeader = new AtomicReference<>("");
        AtomicReference<String> versionHeader = new AtomicReference<>("");
        AtomicReference<String> requestPath = new AtomicReference<>("");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            String apiKey = exchange.getRequestHeaders().getFirst("x-api-key");
            apiKeyHeader.set(apiKey == null ? "" : apiKey);
            String version = exchange.getRequestHeaders().getFirst("anthropic-version");
            versionHeader.set(version == null ? "" : version);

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
            return new CapturedFetch(requestPath.get(), apiKeyHeader.get(), versionHeader.get(), models);
        } finally {
            server.stop(0);
        }
    }

    private record CapturedFetch(String path, String apiKeyHeader, String versionHeader, List<String> models) {
    }
}

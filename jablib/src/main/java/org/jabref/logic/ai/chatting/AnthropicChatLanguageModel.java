package org.jabref.logic.ai.chatting;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.StringJoiner;

import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.URLUtil;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;
import kong.unirest.core.json.JSONArray;
import kong.unirest.core.json.JSONException;
import kong.unirest.core.json.JSONObject;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@NullMarked
public class AnthropicChatLanguageModel implements ChatModel {
    private static final Logger LOGGER = LoggerFactory.getLogger(AnthropicChatLanguageModel.class);

    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final int DEFAULT_MAX_TOKENS = 4096;

    private final String apiKey;
    private final String modelName;
    private final String baseUrl;
    private final HttpClient httpClient;

    public AnthropicChatLanguageModel(String apiKey, String modelName, double temperature, String baseUrl, HttpClient httpClient) {
        this.apiKey = apiKey;
        this.modelName = modelName;
        this.baseUrl = baseUrl;
        this.httpClient = httpClient;
    }

    @Override
    public ChatResponse chat(List<ChatMessage> list) {
        LOGGER.debug("Generating response from Anthropic chat model with {} messages: {}", list.size(), list);

        JSONObject requestBody = buildRequestBody(list);
        String endpoint = buildMessagesEndpoint(baseUrl);

        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                                                        .uri(URLUtil.createUri(endpoint))
                                                        .header("Content-Type", "application/json")
                                                        .header("Accept", "application/json")
                                                        .header("anthropic-version", ANTHROPIC_VERSION)
                                                        .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString(), StandardCharsets.UTF_8));
        if (!apiKey.isBlank()) {
            requestBuilder.header("x-api-key", apiKey);
        }

        HttpResponse<String> response;
        try {
            response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // HttpClient wraps connection failures without a helpful message, so name the URL and the root cause
            Throwable rootCause = e;
            while (rootCause.getCause() != null) {
                rootCause = rootCause.getCause();
            }
            String reason = rootCause.getMessage() == null ? rootCause.getClass().getSimpleName() : rootCause.getMessage();
            // [impl->req~ai.llms.base-url-redacted~1]
            String redactedUrl = FetcherException.getRedactedUrl(baseUrl);
            LOGGER.debug("Could not connect to {}", redactedUrl, e);
            throw new UncheckedIOException(Localization.lang("Could not connect to %0.\n\n%1", redactedUrl, reason), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Request to Anthropic API was interrupted", e);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            // The rationale for RuntimeExceptions in this method:
            // 1. langchain4j error handling is a mess, and it uses RuntimeExceptions
            //    everywhere. Because this method implements a langchain4j interface,
            //    we follow the same "practice".
            // 2. There is no way to encode error information from type system: nor
            //    in the result type, nor "throws" in method signature. Actually,
            //    it's possible, but langchain4j doesn't do it.
            String redactedUrl = FetcherException.getRedactedUrl(baseUrl);
            String sanitizedBody = apiKey.isBlank() ? response.body() : response.body().replace(apiKey, "***");
            LOGGER.debug("Anthropic API request to {} failed with status {}: {}", redactedUrl, response.statusCode(), sanitizedBody);
            throw new RuntimeException("Anthropic API returned status code " + response.statusCode() + ": " + sanitizedBody);
        }

        return parseResponse(response.body());
    }

    private JSONObject buildRequestBody(List<ChatMessage> list) {
        StringJoiner systemPrompt = new StringJoiner("\n\n");
        JSONArray messages = new JSONArray();

        for (ChatMessage chatMessage : list) {
            switch (chatMessage) {
                case SystemMessage systemMessage ->
                        systemPrompt.add(systemMessage.text());
                case AiMessage aiMessage ->
                        messages.put(new JSONObject()
                                .put("role", "assistant")
                                .put("content", aiMessage.text()));
                case ToolExecutionResultMessage toolExecutionResultMessage ->
                        messages.put(new JSONObject()
                                .put("role", "user")
                                .put("content", new JSONArray().put(new JSONObject()
                                        .put("type", "tool_result")
                                        .put("tool_use_id", toolExecutionResultMessage.id())
                                        .put("content", toolExecutionResultMessage.text()))));
                case UserMessage userMessage ->
                        messages.put(new JSONObject()
                                .put("role", "user")
                                .put("content", userMessage.singleText()));
                default ->
                        throw new IllegalStateException("unknown conversion of chat message from langchain4j to Anthropic");
            }
        }

        // Newer Anthropic models deprecate the temperature parameter, so omit it by default.
        JSONObject requestBody = new JSONObject()
                .put("model", modelName)
                .put("max_tokens", DEFAULT_MAX_TOKENS)
                .put("messages", messages);

        if (systemPrompt.length() > 0) {
            requestBody.put("system", systemPrompt.toString());
        }

        return requestBody;
    }

    private static String buildMessagesEndpoint(String baseUrl) {
        String trimmed = baseUrl.trim();
        if (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed + "/messages";
    }

    private static ChatResponse parseResponse(String responseBody) {
        try {
            JSONObject jsonResponse = new JSONObject(responseBody);
            JSONArray contentArray = jsonResponse.optJSONArray("content");
            if (contentArray == null || contentArray.isEmpty()) {
                throw new RuntimeException("Anthropic returned no chat completion");
            }

            StringJoiner textContent = new StringJoiner("");
            for (int i = 0; i < contentArray.length(); i++) {
                JSONObject block = contentArray.getJSONObject(i);
                if ("text".equals(block.optString("type", ""))) {
                    textContent.add(block.optString("text", ""));
                }
            }

            TokenUsage tokenUsage = parseTokenUsage(jsonResponse.optJSONObject("usage"));
            FinishReason finishReason = parseFinishReason(jsonResponse.optString("stop_reason", ""));

            return new ChatResponse.Builder()
                    .aiMessage(new AiMessage(textContent.toString()))
                    .tokenUsage(tokenUsage)
                    .finishReason(finishReason)
                    .build();
        } catch (JSONException e) {
            throw new RuntimeException("Failed to parse Anthropic chat completion response", e);
        }
    }

    private static TokenUsage parseTokenUsage(@Nullable JSONObject usage) {
        if (usage == null) {
            return new TokenUsage(0, 0);
        }
        int inputTokens = usage.optInt("input_tokens", 0);
        int outputTokens = usage.optInt("output_tokens", 0);
        return new TokenUsage(inputTokens, outputTokens);
    }

    private static FinishReason parseFinishReason(String stopReason) {
        return switch (stopReason) {
            case "end_turn",
                 "stop_sequence" ->
                    FinishReason.STOP;
            case "max_tokens" ->
                    FinishReason.LENGTH;
            case "tool_use" ->
                    FinishReason.TOOL_EXECUTION;
            default ->
                    FinishReason.OTHER;
        };
    }
}

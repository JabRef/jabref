package org.jabref.logic.ai.chatting;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.l10n.Localization;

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
public class OpenAiChatLanguageModel implements ChatModel {
    private static final Logger LOGGER = LoggerFactory.getLogger(OpenAiChatLanguageModel.class);

    private final String apiKey;
    private final String modelName;
    private final double temperature;
    private final String baseUrl;
    private final HttpClient httpClient;
    private volatile boolean supportsTemperature = true;

    public OpenAiChatLanguageModel(String apiKey, String modelName, double temperature, String baseUrl, HttpClient httpClient) {
        this.apiKey = apiKey;
        this.modelName = modelName;
        this.temperature = temperature;
        this.baseUrl = baseUrl;
        this.httpClient = httpClient;
    }

    @Override
    public ChatResponse chat(List<ChatMessage> list) {
        LOGGER.debug("Generating response from OpenAI chat model with {} messages: {}", list.size(), list);

        HttpResponse<String> response = sendChatRequest(list, supportsTemperature);

        if (response.statusCode() == 400 && supportsTemperature && isTemperatureUnsupportedError(response.body())) {
            LOGGER.debug("Model {} does not support temperature parameter; retrying without temperature", modelName);
            supportsTemperature = false;
            response = sendChatRequest(list, false);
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
            LOGGER.debug("OpenAI API request to {} failed with status {}: {}", redactedUrl, response.statusCode(), response.body());
            throw new RuntimeException("OpenAI API returned status code " + response.statusCode() + ": " + response.body());
        }

        return parseResponse(response.body());
    }

    private HttpResponse<String> sendChatRequest(List<ChatMessage> list, boolean includeTemperature) {
        JSONObject requestBody = buildRequestBody(list, includeTemperature);
        String endpoint = buildChatCompletionsEndpoint(baseUrl);

        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                                                        .uri(URI.create(endpoint))
                                                        .header("Content-Type", "application/json")
                                                        .header("Accept", "application/json")
                                                        // API requests for Anthropic have to have this field. An older date is chosen to be more compatible with OpenAI-API, even though it's not the same.
                                                        .header("anthropic-version", "2023-06-01")
                                                        .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString(), StandardCharsets.UTF_8));
        if (!apiKey.isBlank()) {
            requestBuilder.header("Authorization", "Bearer " + apiKey);
        }

        try {
            return httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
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
            throw new RuntimeException("Request to OpenAI API was interrupted", e);
        }
    }

    private static boolean isTemperatureUnsupportedError(String responseBody) {
        try {
            JSONObject json = new JSONObject(responseBody);
            JSONObject error = json.optJSONObject("error");
            if (error == null) {
                return false;
            }
            String message = error.optString("message", "").toLowerCase(Locale.ROOT);
            String param = error.optString("param", "").toLowerCase(Locale.ROOT);
            return "temperature".equals(param) || message.contains("temperature");
        } catch (JSONException _) {
            return false;
        }
    }

    private JSONObject buildRequestBody(List<ChatMessage> list, boolean includeTemperature) {
        JSONArray messages = new JSONArray();
        for (ChatMessage chatMessage : list) {
            JSONObject messageJson = switch (chatMessage) {
                case AiMessage aiMessage ->
                        new JSONObject()
                                .put("role", "assistant")
                                .put("content", aiMessage.text());
                case SystemMessage systemMessage ->
                        new JSONObject()
                                .put("role", "system")
                                .put("content", systemMessage.text());
                case ToolExecutionResultMessage toolExecutionResultMessage ->
                        new JSONObject()
                                .put("role", "tool")
                                .put("tool_call_id", toolExecutionResultMessage.id())
                                .put("content", toolExecutionResultMessage.text());
                case UserMessage userMessage ->
                        new JSONObject()
                                .put("role", "user")
                                .put("content", userMessage.singleText());
                default ->
                        throw new IllegalStateException("unknown conversion of chat message from langchain4j to OpenAI");
            };
            messages.put(messageJson);
        }

        JSONObject requestBody = new JSONObject()
                .put("model", modelName)
                .put("n", 1)
                .put("messages", messages);
        if (includeTemperature) {
            requestBody.put("temperature", temperature);
        }
        return requestBody;
    }

    private static String buildChatCompletionsEndpoint(String baseUrl) {
        String trimmed = baseUrl.trim();
        if (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed + "/chat/completions";
    }

    private static ChatResponse parseResponse(String responseBody) {
        try {
            JSONObject jsonResponse = new JSONObject(responseBody);
            JSONArray choices = jsonResponse.optJSONArray("choices");
            if (choices == null || choices.isEmpty()) {
                throw new RuntimeException("OpenAI returned no chat completion");
            }

            JSONObject firstChoice = choices.getJSONObject(0);
            JSONObject message = firstChoice.getJSONObject("message");
            String content = message.optString("content", "");

            TokenUsage tokenUsage = parseTokenUsage(jsonResponse.optJSONObject("usage"));
            FinishReason finishReason = parseFinishReason(firstChoice.optString("finish_reason", ""));

            return new ChatResponse.Builder()
                    .aiMessage(new AiMessage(content))
                    .tokenUsage(tokenUsage)
                    .finishReason(finishReason)
                    .build();
        } catch (JSONException e) {
            throw new RuntimeException("Failed to parse OpenAI chat completion response", e);
        }
    }

    private static TokenUsage parseTokenUsage(@Nullable JSONObject usage) {
        if (usage == null) {
            return new TokenUsage(0, 0);
        }
        int promptTokens = usage.optInt("prompt_tokens", 0);
        int completionTokens = usage.optInt("completion_tokens", 0);
        return new TokenUsage(promptTokens, completionTokens);
    }

    private static FinishReason parseFinishReason(String finishReason) {
        return switch (finishReason) {
            case "stop" ->
                    FinishReason.STOP;
            case "length" ->
                    FinishReason.LENGTH;
            case "tool_calls" ->
                    FinishReason.TOOL_EXECUTION;
            case "content_filter" ->
                    FinishReason.CONTENT_FILTER;
            default ->
                    FinishReason.OTHER;
        };
    }
}

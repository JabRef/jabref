package org.jabref.logic.ai.models;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.chatting.PredefinedChatModelUtil;
import org.jabref.logic.ai.chatting.util.ChatModelFactory;
import org.jabref.model.ai.llm.AiProvider;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;
import dev.langchain4j.model.anthropic.AnthropicModelCatalog;
import dev.langchain4j.model.catalog.ModelCatalog;
import dev.langchain4j.model.catalog.ModelDescription;
import dev.langchain4j.model.googleai.GoogleAiGeminiModelCatalog;
import dev.langchain4j.model.mistralai.MistralAiModelCatalog;
import dev.langchain4j.model.openai.OpenAiModelCatalog;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Service for managing AI models from different providers.
/// Provides both static (hardcoded) and dynamic (API-fetched) model lists.
@NullMarked
public class AiModelService {
    private static final Logger LOGGER = LoggerFactory.getLogger(AiModelService.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    /// Gets the list of available models for the given provider.
    /// First attempts to fetch models dynamically from the API.
    /// If that fails or times out, falls back to the hardcoded list.
    ///
    /// @param aiProvider The AI provider
    /// @param apiBaseUrl The base URL for the API
    /// @param apiKey     The API key for authentication (may be null)
    /// @return A list of available model names
    public List<String> getAvailableModels(AiProvider aiProvider, String apiBaseUrl, @Nullable String apiKey) {
        List<String> dynamicModels = fetchModelsSynchronously(aiProvider, apiBaseUrl, apiKey);

        if (!dynamicModels.isEmpty()) {
            LOGGER.debug("Using {} dynamic models for {}", dynamicModels.size(), aiProvider.name());
            return dynamicModels;
        }

        List<String> staticModels = getStaticModels(aiProvider);
        LOGGER.debug("Using {} hardcoded models for {}", staticModels.size(), aiProvider.name());
        return staticModels;
    }

    /// Gets the list of available models for the given provider, using only hardcoded values.
    ///
    /// @param aiProvider The AI provider
    /// @return A list of available model names
    public List<String> getStaticModels(AiProvider aiProvider) {
        return PredefinedChatModelUtil.getAvailableModels(aiProvider);
    }

    /// Sends a minimal chat request, which verifies provider, model name, API key, and API base URL in one call.
    /// A chat request is used instead of listing models, because it works for every provider.
    ///
    /// @return the reply of the model
    public String testConnection(AiProvider aiProvider, String modelName, String apiKey, @Nullable Double temperature, String apiBaseUrl, int contextWindowSize, TokenEstimatorKind tokenEstimatorKind) {
        ChatModel chatModel = ChatModelFactory.create(aiProvider, modelName, apiKey, temperature, apiBaseUrl, contextWindowSize, tokenEstimatorKind);
        return chatModel.chat(List.of(UserMessage.from("Reply with OK."))).aiMessage().text();
    }

    /// Servers report a model they do not have with a "not found" message, e.g., Ollama: `model 'gpt-oss20b' not found`.
    public static boolean isModelNotFound(Exception exception) {
        return Optional.ofNullable(exception.getMessage())
                       .map(message -> message.contains("not found"))
                       .orElse(false);
    }

    /// Synchronously fetches the list of available models from the API.
    /// This method will block until the fetch completes or the HTTP client times out.
    ///
    /// @param aiProvider The AI provider
    /// @param apiBaseUrl The base URL for the API
    /// @param apiKey     The API key for authentication (may be null)
    /// @return A list of model names, or an empty list if the fetch fails
    public List<String> fetchModelsSynchronously(AiProvider aiProvider, String apiBaseUrl, @Nullable String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            LOGGER.debug("API key is not provided for {}, skipping model fetch", aiProvider.name());
            return List.of();
        }

        Optional<ModelCatalog> catalog = createModelCatalog(aiProvider, apiBaseUrl, apiKey);
        if (catalog.isEmpty()) {
            return List.of();
        }

        try {
            List<String> models = catalog.get()
                                         .listModels()
                                         .stream()
                                         .map(ModelDescription::name)
                                         .toList();
            LOGGER.debug("Successfully fetched {} models from {}", models.size(), aiProvider.name());
            return models;
        } catch (RuntimeException e) {
            // JdkHttpClient wraps IOException in RuntimeException; LangChain4jException and IllegalArgumentException also extend RuntimeException.
            LOGGER.warn("Could not fetch models from {}", aiProvider.name(), e);
            return List.of();
        }
    }

    private Optional<ModelCatalog> createModelCatalog(AiProvider aiProvider, String apiBaseUrl, String apiKey) {
        JdkHttpClientBuilder httpClientBuilder = JdkHttpClient.builder()
                                                              .httpClientBuilder(HttpClient.newBuilder()
                                                                                           .connectTimeout(CONNECT_TIMEOUT));
        return switch (aiProvider) {
            case OPEN_AI ->
                    Optional.of(OpenAiModelCatalog.builder()
                                                  .apiKey(apiKey)
                                                  .baseUrl(apiBaseUrl)
                                                  .httpClientBuilder(httpClientBuilder)
                                                  .connectTimeout(CONNECT_TIMEOUT)
                                                  .readTimeout(READ_TIMEOUT)
                                                  .build());
            case MISTRAL_AI ->
                    Optional.of(MistralAiModelCatalog.builder()
                                                     .apiKey(apiKey)
                                                     .baseUrl(apiBaseUrl)
                                                     .httpClientBuilder(httpClientBuilder)
                                                     .timeout(READ_TIMEOUT)
                                                     .build());
            case ANTHROPIC ->
                    Optional.of(AnthropicModelCatalog.builder()
                                                     .apiKey(apiKey)
                                                     .baseUrl(apiBaseUrl)
                                                     .httpClientBuilder(httpClientBuilder)
                                                     .timeout(READ_TIMEOUT)
                                                     .build());
            case GEMINI ->
                    Optional.of(GoogleAiGeminiModelCatalog.builder()
                                                          .apiKey(apiKey)
                                                          .baseUrl(apiBaseUrl)
                                                          .httpClientBuilder(httpClientBuilder)
                                                          .timeout(READ_TIMEOUT)
                                                          .build());
            case HUGGING_FACE,
                 DEBUG ->
                    Optional.empty();
        };
    }
}

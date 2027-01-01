package org.jabref.logic.ai.models;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.chatting.PredefinedChatModelUtil;
import org.jabref.logic.ai.chatting.util.ChatModelFactory;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.llm.LlmProviderType;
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
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Service for managing AI models from different providers.
/// Provides both static (hardcoded) and dynamic (API-fetched) model lists, plus connection testing.
public class AiModelService {
    private static final Logger LOGGER = LoggerFactory.getLogger(AiModelService.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    /// Gets the list of available models for the given provider type.
    /// First attempts to fetch models dynamically from the API.
    /// If that fails or times out, falls back to the hardcoded list.
    public List<String> getAvailableModels(LlmProviderType providerType, String apiBaseUrl, String apiKey) {
        List<String> dynamicModels = fetchModelsSynchronously(providerType, apiBaseUrl, apiKey);

        if (!dynamicModels.isEmpty()) {
            LOGGER.debug("Using {} dynamic models for {}", dynamicModels.size(), providerType.name());
            return dynamicModels;
        }

        List<String> staticModels = getStaticModels(providerType);
        LOGGER.debug("Using {} hardcoded models for {}", staticModels.size(), providerType.name());
        return staticModels;
    }

    /// Gets the list of available models for the given provider type, using only hardcoded values.
    public List<String> getStaticModels(LlmProviderType providerType) {
        return PredefinedChatModelUtil.getAvailableModels(providerType);
    }

    /// Sends a minimal chat request, verifying provider, chat model, API key, and API base URL in one call.
    ///
    /// @return the reply of the model
    public String testConnection(
            LlmProviderType providerType,
            String modelName,
            String apiKey,
            @Nullable Double temperature,
            String apiBaseUrl,
            int contextWindowSize,
            TokenEstimatorKind tokenEstimatorKind
    ) {
        ChatModel chatModel = ChatModelFactory.create(providerType, modelName, apiKey, temperature, apiBaseUrl, contextWindowSize, tokenEstimatorKind);
        return chatModel.chat(List.of(UserMessage.from("Reply with OK."))).aiMessage().text();
    }

    /// Tests connectivity and authentication for an LLM provider without requiring a specific chat model.
    public void testProviderConnection(LlmProviderType providerType, String apiBaseUrl, String apiKey) throws IOException, InterruptedException {
        if (!providerType.supportsConnectionTest()) {
            return;
        }
        if (providerType.requiresApiKey() && StringUtil.isBlank(apiKey)) {
            throw new IllegalArgumentException(Localization.lang("An API key has to be provided"));
        }

        if (providerType == LlmProviderType.HUGGING_FACE) {
            testHuggingFaceConnection(apiKey);
            return;
        }

        Optional<ModelCatalog> catalog = createModelCatalog(providerType, apiBaseUrl, apiKey);
        if (catalog.isPresent()) {
            try {
                catalog.get().listModels();
            } catch (RuntimeException e) {
                String redactedUrl = FetcherException.getRedactedUrl(apiBaseUrl);
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                throw new IOException(Localization.lang("Could not connect to %0.\n\n%1", redactedUrl, reason), e);
            }
        }
    }

    private void testHuggingFaceConnection(String apiKey) throws IOException, InterruptedException {
        URI uri;
        try {
            uri = new URI("https://huggingface.co/api/whoami-v2");
        } catch (URISyntaxException e) {
            throw new IOException("Invalid Hugging Face whoami URI", e);
        }
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()) {
            HttpRequest request = HttpRequest.newBuilder(uri)
                                             .timeout(READ_TIMEOUT)
                                             .header("Authorization", "Bearer " + apiKey.trim())
                                             .GET()
                                             .build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException(Localization.lang("Connection failed with HTTP status %0", response.statusCode()));
            }
        }
    }

    /// Servers report a model they do not have with a "not found" message, e.g., Ollama: `model 'gpt-oss20b' not found`.
    public static boolean isModelNotFound(Exception exception) {
        return Optional.ofNullable(exception.getMessage())
                       .map(message -> message.contains("not found"))
                       .orElse(false);
    }

    /// Synchronously fetches the list of available models from the API.
    /// This method will block until the fetch completes or the HTTP client times out.
    public List<String> fetchModelsSynchronously(LlmProviderType providerType, String apiBaseUrl, String apiKey) {
        if (providerType.requiresApiKey() && StringUtil.isBlank(apiKey)) {
            LOGGER.debug("API key is not provided for {}, skipping model fetch", providerType.name());
            return List.of();
        }

        Optional<ModelCatalog> catalog = createModelCatalog(providerType, apiBaseUrl, apiKey);
        if (catalog.isEmpty()) {
            return List.of();
        }

        try {
            List<String> models = catalog.get()
                                         .listModels()
                                         .stream()
                                         .map(ModelDescription::name)
                                         .toList();
            LOGGER.debug("Successfully fetched {} models from {}", models.size(), providerType.name());
            return models;
        } catch (RuntimeException e) {
            // JdkHttpClient wraps IOException in RuntimeException; LangChain4jException and IllegalArgumentException also extend RuntimeException.
            LOGGER.warn("Could not fetch models from {}", providerType.name(), e);
            return List.of();
        }
    }

    private Optional<ModelCatalog> createModelCatalog(LlmProviderType providerType, String apiBaseUrl, String apiKey) {
        JdkHttpClientBuilder httpClientBuilder = JdkHttpClient.builder()
                                                              .httpClientBuilder(HttpClient.newBuilder()
                                                                                           .connectTimeout(CONNECT_TIMEOUT));
        // Local OpenAI-compatible servers (e.g., Ollama, vLLM) often do not require an API key,
        // while LangChain4j's OpenAiModelCatalog rejects blank keys, so a non-empty placeholder string is passed.
        String openAiApiKey = StringUtil.isBlank(apiKey) ? "not-needed" : apiKey;

        return switch (providerType) {
            case OPEN_AI,
                 OPEN_AI_COMPATIBLE ->
                    Optional.of(OpenAiModelCatalog.builder()
                                                  .apiKey(openAiApiKey)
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

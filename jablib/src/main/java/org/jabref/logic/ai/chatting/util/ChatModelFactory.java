package org.jabref.logic.ai.chatting.util;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.chatting.JvmOpenAiChatLanguageModel;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.tokenization.logic.TokenEstimator;
import org.jabref.logic.ai.tokenization.util.TokenEstimatorFactory;
import org.jabref.model.ai.llm.AiProvider;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.mistralai.MistralAiChatModel;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Static factory for creating [ChatModel] instances.
///
/// The underlying LangChain4j model, API key lookup, [HttpClient], and [ExecutorService]
/// are initialized lazily on the first `chat(...)` call so creating a [ChatModel] does not
/// access the keyring or allocate connection resources upfront.
/// The returned model implements [AutoCloseable]; callers should close it
/// when it is no longer needed so any allocated resources are released.
@NullMarked
public final class ChatModelFactory {
    private static final Duration CONNECTION_TIMEOUT = Duration.ofSeconds(5);

    private ChatModelFactory() {
        throw new UnsupportedOperationException("cannot instantiate a utility class");
    }

    /// Creates a [ChatModel] from explicit parameters.
    /// All decisions about provider, model name, API key, etc. must be made by the caller.
    public static ChatModel create(
            AiProvider provider,
            String modelName,
            String apiKey,
            double temperature,
            // [impl->req~ai.llms.custom.base-url~1]
            // [impl->feat~ai.llms.custom~1]
            String baseUrl,
            int contextWindowSize,
            TokenEstimatorKind tokenEstimatorKind
    ) {
        return create(provider, modelName, () -> apiKey, temperature, baseUrl, contextWindowSize, tokenEstimatorKind);
    }

    /// Creates a [ChatModel] that resolves its API key lazily via `apiKeySupplier` on the first chat call.
    public static ChatModel create(
            AiProvider provider,
            String modelName,
            Supplier<String> apiKeySupplier,
            double temperature,
            // [impl->req~ai.llms.custom.base-url~1]
            // [impl->feat~ai.llms.custom~1]
            String baseUrl,
            int contextWindowSize,
            TokenEstimatorKind tokenEstimatorKind
    ) {
        TokenEstimator tokenEstimator = TokenEstimatorFactory.create(tokenEstimatorKind);
        return new ChatModelImpl(
                apiKeySupplier,
                tokenEstimator,
                provider,
                modelName,
                temperature,
                baseUrl,
                contextWindowSize
        );
    }

    public static ChatModel create(AiPreferences aiPreferences) {
        AiProvider provider = aiPreferences.getAiProvider();
        return create(
                provider,
                aiPreferences.getSelectedChatModel(),
                () -> aiPreferences.getApiKeyForAiProvider(provider),
                aiPreferences.getTemperature(),
                aiPreferences.getSelectedApiBaseUrl(),
                aiPreferences.getContextWindowSize(),
                aiPreferences.getTokenEstimatorKind()
        );
    }

    private static class ChatModelImpl implements ChatModel {
        private final Supplier<String> apiKeySupplier;
        private final TokenEstimator tokenEstimator;
        private final AiProvider provider;
        private final String name;
        private final double temperature;
        private final String baseUrl;
        private final int contextWindowSize;

        private volatile dev.langchain4j.model.chat.@Nullable ChatModel delegate;
        private @Nullable HttpClient httpClient;
        private @Nullable ExecutorService executorService;

        ChatModelImpl(
                Supplier<String> apiKeySupplier,
                TokenEstimator tokenEstimator,
                AiProvider provider,
                String name,
                double temperature,
                String baseUrl,
                int contextWindowSize
        ) {
            this.apiKeySupplier = apiKeySupplier;
            this.tokenEstimator = tokenEstimator;
            this.provider = provider;
            this.name = name;
            this.temperature = temperature;
            this.baseUrl = baseUrl;
            this.contextWindowSize = contextWindowSize;
        }

        private synchronized dev.langchain4j.model.chat.ChatModel getOrCreateDelegate() {
            if (delegate != null) {
                return delegate;
            }

            String apiKey = apiKeySupplier.get();

            ExecutorService executor = Executors.newSingleThreadExecutor(
                    new ThreadFactoryBuilder().setNameFormat("ai-api-connection-pool-%d").build()
            );
            HttpClient client = HttpClient.newBuilder()
                                          .connectTimeout(CONNECTION_TIMEOUT)
                                          .executor(executor)
                                          .build();

            dev.langchain4j.model.chat.ChatModel model = switch (provider) {
                case OPEN_AI, HUGGING_FACE -> // NOTE: Hugging Face is implemented via OpenAI API.
                        new JvmOpenAiChatLanguageModel(apiKey, name, temperature, baseUrl, client);
                case MISTRAL_AI ->
                        MistralAiChatModel.builder()
                                          .apiKey(apiKey)
                                          .modelName(name)
                                          .temperature(temperature)
                                          .baseUrl(baseUrl)
                                          .logRequests(true)
                                          .logResponses(true)
                                          .build();
                case GEMINI -> // NOTE: GoogleAiGeminiChatModel doesn't support API base URL.
                        GoogleAiGeminiChatModel.builder()
                                               .apiKey(apiKey)
                                               .modelName(name)
                                               .temperature(temperature)
                                               .logRequestsAndResponses(true)
                                               .build();
            };

            this.executorService = executor;
            this.httpClient = client;
            this.delegate = model;
            return model;
        }

        @Override
        public ChatResponse chat(List<dev.langchain4j.data.message.ChatMessage> messages) {
            dev.langchain4j.model.chat.ChatModel model = delegate;
            if (model == null) {
                model = getOrCreateDelegate();
            }
            return model.chat(messages);
        }

        @Override
        public TokenEstimator getTokenizer() {
            return tokenEstimator;
        }

        @Override
        public AiProvider getAiProvider() {
            return provider;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public int getContextWindowSize() {
            return contextWindowSize;
        }

        @Override
        public synchronized void close() {
            if (httpClient != null) {
                httpClient.shutdownNow();
            }
            if (executorService != null) {
                executorService.shutdownNow();
            }
        }
    }
}

package org.jabref.logic.ai.chatting.util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.chatting.DebugAiProvider;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.tokenization.logic.TokenEstimator;
import org.jabref.logic.ai.tokenization.util.TokenEstimatorFactory;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.ai.llm.AiProvider;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import dev.langchain4j.exception.LangChain4jException;
import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.mistralai.MistralAiChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Static factory for creating [ChatModel] instances.
///
/// Each call creates its own [ExecutorService] for the underlying [HttpClient].
/// The returned model implements [AutoCloseable]; callers should close it
/// when it is no longer needed so the underlying resources are released.
///
/// Returns `null` when AI is disabled or the API key is empty.
public final class ChatModelFactory {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatModelFactory.class);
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
        TokenEstimator tokenEstimator = TokenEstimatorFactory.create(tokenEstimatorKind);

        ExecutorService executorService = Executors.newSingleThreadExecutor(
                new ThreadFactoryBuilder()
                        .setNameFormat("ai-api-connection-pool-%d")
                        .setDaemon(true)
                        .build()
        );
        JdkHttpClientBuilder httpClientBuilder = JdkHttpClient.builder()
                                                              .httpClientBuilder(HttpClient.newBuilder()
                                                                                           .connectTimeout(CONNECTION_TIMEOUT)
                                                                                           .executor(executorService));

        @Nullable Supplier<dev.langchain4j.model.chat.ChatModel> fallbackWithoutTemperature = null;

        dev.langchain4j.model.chat.ChatModel langchainModel = switch (provider) {
            case OPEN_AI,
                 HUGGING_FACE -> // NOTE: Hugging Face is implemented via OpenAI API.
                    OpenAiChatModel.builder()
                                   .apiKey(apiKey)
                                   .modelName(modelName)
                                   .temperature(temperature)
                                   .baseUrl(baseUrl)
                                   .httpClientBuilder(httpClientBuilder)
                                   .logRequests(true)
                                   .logResponses(true)
                                   .build();
            case MISTRAL_AI ->
                    MistralAiChatModel.builder()
                                      .apiKey(apiKey)
                                      .modelName(modelName)
                                      .temperature(temperature)
                                      .baseUrl(baseUrl)
                                      .logRequests(true)
                                      .logResponses(true)
                                      .build();
            case GEMINI -> // NOTE: GoogleAiGeminiChatModel doesn't support API base URL.
                    GoogleAiGeminiChatModel.builder()
                                           .apiKey(apiKey)
                                           .modelName(modelName)
                                           .temperature(temperature)
                                           .logRequestsAndResponses(true)
                                           .build();
            case ANTHROPIC -> {
                fallbackWithoutTemperature = () -> AnthropicChatModel.builder()
                                                                     .apiKey(apiKey)
                                                                     .modelName(modelName)
                                                                     .baseUrl(baseUrl)
                                                                     .httpClientBuilder(httpClientBuilder)
                                                                     .logRequests(true)
                                                                     .logResponses(true)
                                                                     .build();
                yield AnthropicChatModel.builder()
                                        .apiKey(apiKey)
                                        .modelName(modelName)
                                        .temperature(temperature)
                                        .baseUrl(baseUrl)
                                        .httpClientBuilder(httpClientBuilder)
                                        .logRequests(true)
                                        .logResponses(true)
                                        .build();
            }
            case DEBUG ->
                    new DebugAiProvider();
        };

        return new ChatModelImpl(langchainModel, fallbackWithoutTemperature, tokenEstimator, provider, modelName, baseUrl, contextWindowSize, executorService);
    }

    public static ChatModel create(AiPreferences aiPreferences) {
        if (aiPreferences.getEnableAiDebugProvider()) {
            // [impl->req~ai.llms.providers.debug~1]
            return create(
                    AiProvider.DEBUG,
                    "debug",
                    "",
                    aiPreferences.getTemperature(),
                    AiProvider.DEBUG.getApiUrl(),
                    aiPreferences.getContextWindowSize(),
                    aiPreferences.getTokenEstimatorKind()
            );
        }
        return create(
                aiPreferences.getAiProvider(),
                aiPreferences.getSelectedChatModel(),
                aiPreferences.getApiKeyForAiProvider(aiPreferences.getAiProvider()),
                aiPreferences.getTemperature(),
                aiPreferences.getSelectedApiBaseUrl(),
                aiPreferences.getContextWindowSize(),
                aiPreferences.getTokenEstimatorKind()
        );
    }

    private static class ChatModelImpl implements ChatModel {
        private volatile dev.langchain4j.model.chat.ChatModel delegate;
        private volatile @Nullable Supplier<dev.langchain4j.model.chat.ChatModel> fallbackWithoutTemperature;
        private final TokenEstimator tokenEstimator;
        private final AiProvider provider;
        private final String name;
        private final String baseUrl;
        private final int contextWindowSize;
        private final ExecutorService executorService;

        ChatModelImpl(
                dev.langchain4j.model.chat.ChatModel delegate,
                @Nullable Supplier<dev.langchain4j.model.chat.ChatModel> fallbackWithoutTemperature,
                TokenEstimator tokenEstimator,
                AiProvider provider,
                String name,
                String baseUrl,
                int contextWindowSize,
                ExecutorService executorService
        ) {
            this.delegate = delegate;
            this.fallbackWithoutTemperature = fallbackWithoutTemperature;
            this.tokenEstimator = tokenEstimator;
            this.provider = provider;
            this.name = name;
            this.baseUrl = baseUrl;
            this.contextWindowSize = contextWindowSize;
            this.executorService = executorService;
        }

        @Override
        public ChatResponse chat(List<dev.langchain4j.data.message.ChatMessage> messages) {
            try {
                return delegate.chat(messages);
            } catch (LangChain4jException | UncheckedIOException e) {
                if (fallbackWithoutTemperature != null && isTemperatureUnsupportedError(e)) {
                    LOGGER.debug("Model {} does not support temperature parameter; retrying without temperature", name);
                    delegate = fallbackWithoutTemperature.get();
                    fallbackWithoutTemperature = null;
                    try {
                        return delegate.chat(messages);
                    } catch (LangChain4jException | UncheckedIOException retryException) {
                        throw wrapConnectionFailureIfApplicable(retryException);
                    }
                }
                throw wrapConnectionFailureIfApplicable(e);
            }
        }

        private RuntimeException wrapConnectionFailureIfApplicable(RuntimeException exception) {
            Throwable connectionCause = findCause(exception, IOException.class);
            if (connectionCause == null) {
                connectionCause = findCause(exception, UnresolvedAddressException.class);
            }
            if (connectionCause == null) {
                return exception;
            }
            Throwable rootCause = connectionCause;
            while (rootCause.getCause() != null) {
                rootCause = rootCause.getCause();
            }
            String reason = rootCause.getMessage() == null ? rootCause.getClass().getSimpleName() : rootCause.getMessage();
            // [impl->req~ai.llms.base-url-redacted~1]
            String redactedUrl = FetcherException.getRedactedUrl(baseUrl);
            LOGGER.debug("Could not connect to {}", redactedUrl, exception);
            return new UncheckedIOException(
                    Localization.lang("Could not connect to %0.\n\n%1", redactedUrl, reason),
                    connectionCause instanceof IOException ioException ? ioException : new IOException(connectionCause)
            );
        }

        private static <T extends Throwable> @Nullable T findCause(Throwable throwable, Class<T> type) {
            Throwable current = throwable;
            while (current != null) {
                if (type.isInstance(current)) {
                    return type.cast(current);
                }
                current = current.getCause();
            }
            return null;
        }

        private static boolean isTemperatureUnsupportedError(Throwable throwable) {
            String message = throwable.getMessage();
            return message != null && message.toLowerCase(Locale.ROOT).contains("temperature");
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
        public void close() {
            executorService.shutdownNow();
        }
    }
}

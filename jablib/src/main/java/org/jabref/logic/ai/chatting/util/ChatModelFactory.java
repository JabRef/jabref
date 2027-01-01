package org.jabref.logic.ai.chatting.util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import javafx.beans.Observable;
import javafx.beans.binding.ObjectBinding;
import javafx.beans.value.ObservableValue;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.chatting.DebugAiProvider;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.tokenization.logic.TokenEstimator;
import org.jabref.logic.ai.tokenization.util.TokenEstimatorFactory;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.ObservablesHelper;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

import dev.langchain4j.exception.LangChain4jException;
import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.mistralai.MistralAiChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Static factory for creating [ChatModel] instances.
///
/// The underlying LangChain4j model and API key lookup are initialized lazily on the first `chat(...)` call
/// so creating a [ChatModel] does not access the keyring or allocate connection resources upfront.
@NullMarked
public final class ChatModelFactory {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatModelFactory.class);
    private static final Duration CONNECTION_TIMEOUT = Duration.ofSeconds(5);

    private ChatModelFactory() {
        throw new UnsupportedOperationException("cannot instantiate a utility class");
    }

    /// Creates a [ChatModel] from explicit parameters.
    /// All decisions about provider type, model name, API key, etc. must be made by the caller.
    public static ChatModel create(
            LlmProviderType providerType,
            String modelName,
            String apiKey,
            @Nullable Double temperature,
            // [impl->req~ai.llms.custom.base-url~1]
            // [impl->feat~ai.llms.custom~1]
            String baseUrl,
            int contextWindowSize,
            TokenEstimatorKind tokenEstimatorKind
    ) {
        return create(providerType, modelName, () -> apiKey, temperature, baseUrl, contextWindowSize, tokenEstimatorKind);
    }

    /// Creates a [ChatModel] that resolves its API key lazily via `apiKeySupplier` on the first chat call.
    public static ChatModel create(
            LlmProviderType providerType,
            String modelName,
            Supplier<String> apiKeySupplier,
            @Nullable Double temperature,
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
                providerType,
                modelName,
                temperature,
                baseUrl,
                contextWindowSize
        );
    }

    public static ChatModel create(
            LlmProvider provider,
            AiAgent agent,
            String apiKey,
            TokenEstimatorKind tokenEstimatorKind
    ) {
        return create(provider, agent, () -> apiKey, tokenEstimatorKind);
    }

    public static ChatModel create(
            LlmProvider provider,
            AiAgent agent,
            Supplier<String> apiKeySupplier,
            TokenEstimatorKind tokenEstimatorKind
    ) {
        return create(
                provider.type(),
                agent.chatModel(),
                apiKeySupplier,
                agent.temperature(),
                provider.apiBaseUrl(),
                agent.contextWindowSize(),
                tokenEstimatorKind
        );
    }

    public static Optional<ChatModel> create(AiPreferences aiPreferences, AiAgent agent) {
        return aiPreferences.getProvider(agent.providerId())
                            .map(provider -> create(
                                    provider,
                                    agent,
                                    () -> aiPreferences.getApiKeyForProvider(provider.id()),
                                    aiPreferences.getTokenEstimatorKind()
                            ));
    }

    public static Optional<ChatModel> createDefault(AiPreferences aiPreferences) {
        if (!aiPreferences.getAiEnabled()) {
            return Optional.empty();
        }
        return aiPreferences.getDefaultAgent()
                            .flatMap(agent -> create(aiPreferences, agent));
    }

    /// Creates a reactive [ChatModel] binding that recomputes only when `agentProperty` or its
    /// underlying provider, API key, or token estimator in `aiPreferences` changes.
    public static ObjectBinding<@Nullable ChatModel> createBinding(
            AiPreferences aiPreferences,
            ObservableValue<@Nullable AiAgent> agentProperty
    ) {
        List<Observable> dependencies = new ArrayList<>(aiPreferences.getChatModelProperties());
        dependencies.add(agentProperty);
        return ObservablesHelper.createObjectBinding(
                () -> Optional.ofNullable(agentProperty.getValue())
                              .flatMap(agent -> create(aiPreferences, agent))
                              .orElse(null),
                dependencies
        );
    }

    private static dev.langchain4j.model.chat.ChatModel createOpenAiModel(
            String modelName,
            String apiKey,
            @Nullable Double temperature,
            String baseUrl,
            JdkHttpClientBuilder httpClientBuilder
    ) {
        // Local OpenAI-compatible servers (e.g., Ollama, vLLM) often do not require an API key,
        // while LangChain4j's OpenAiChatModel rejects blank keys, so a non-empty placeholder string is passed.
        String effectiveApiKey = StringUtil.isBlank(apiKey) ? "not-needed" : apiKey;
        OpenAiChatModel.OpenAiChatModelBuilder builder = OpenAiChatModel.builder()
                                                                        .apiKey(effectiveApiKey)
                                                                        .modelName(modelName)
                                                                        .baseUrl(baseUrl)
                                                                        .httpClientBuilder(httpClientBuilder)
                                                                        .logRequests(true)
                                                                        .logResponses(true);

        // [impl->req~ai.expert-settings.chat-inference-global.temperature~1]
        if (temperature != null) {
            builder.temperature(temperature);
        }

        return builder.build();
    }

    private static dev.langchain4j.model.chat.ChatModel createMistralAiModel(
            String modelName,
            String apiKey,
            @Nullable Double temperature,
            String baseUrl
    ) {
        MistralAiChatModel.MistralAiChatModelBuilder builder = MistralAiChatModel.builder()
                                                                                 .apiKey(apiKey)
                                                                                 .modelName(modelName)
                                                                                 .baseUrl(baseUrl)
                                                                                 .logRequests(true)
                                                                                 .logResponses(true);

        // [impl->req~ai.expert-settings.chat-inference-global.temperature~1]
        if (temperature != null) {
            builder.temperature(temperature);
        }

        return builder.build();
    }

    private static dev.langchain4j.model.chat.ChatModel createGeminiModel(
            String modelName,
            String apiKey,
            @Nullable Double temperature
    ) {
        // NOTE: GoogleAiGeminiChatModel doesn't support API base URL.
        GoogleAiGeminiChatModel.GoogleAiGeminiChatModelBuilder builder = GoogleAiGeminiChatModel.builder()
                                                                                                .apiKey(apiKey)
                                                                                                .modelName(modelName)
                                                                                                .logRequestsAndResponses(true);

        // [impl->req~ai.expert-settings.chat-inference-global.temperature~1]
        if (temperature != null) {
            builder.temperature(temperature);
        }

        return builder.build();
    }

    private static dev.langchain4j.model.chat.ChatModel createAnthropicModel(
            String modelName,
            String apiKey,
            @Nullable Double temperature,
            String baseUrl,
            JdkHttpClientBuilder httpClientBuilder
    ) {
        AnthropicChatModel.AnthropicChatModelBuilder builder = AnthropicChatModel.builder()
                                                                                 .apiKey(apiKey)
                                                                                 .modelName(modelName)
                                                                                 .baseUrl(baseUrl)
                                                                                 .httpClientBuilder(httpClientBuilder)
                                                                                 .logRequests(true)
                                                                                 .logResponses(true);

        // [impl->req~ai.expert-settings.chat-inference-global.temperature~1]
        if (temperature != null) {
            builder.temperature(temperature);
        }

        return builder.build();
    }

    private static class ChatModelImpl implements ChatModel {
        private final Supplier<String> apiKeySupplier;
        private final TokenEstimator tokenEstimator;
        private final LlmProviderType providerType;
        private final String name;
        private final @Nullable Double temperature;
        private final String baseUrl;
        private final int contextWindowSize;

        private volatile dev.langchain4j.model.chat.@Nullable ChatModel delegate;

        ChatModelImpl(
                Supplier<String> apiKeySupplier,
                TokenEstimator tokenEstimator,
                LlmProviderType providerType,
                String name,
                @Nullable Double temperature,
                String baseUrl,
                int contextWindowSize
        ) {
            this.apiKeySupplier = apiKeySupplier;
            this.tokenEstimator = tokenEstimator;
            this.providerType = providerType;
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

            JdkHttpClientBuilder httpClientBuilder = JdkHttpClient.builder()
                                                                  .httpClientBuilder(HttpClient.newBuilder()
                                                                                               .connectTimeout(CONNECTION_TIMEOUT));

            dev.langchain4j.model.chat.ChatModel model = switch (providerType) {
                case OPEN_AI,
                     OPEN_AI_COMPATIBLE,
                     HUGGING_FACE ->
                        createOpenAiModel(name, apiKey, temperature, baseUrl, httpClientBuilder);
                case MISTRAL_AI ->
                        createMistralAiModel(name, apiKey, temperature, baseUrl);
                case GEMINI ->
                        createGeminiModel(name, apiKey, temperature);
                case ANTHROPIC ->
                        createAnthropicModel(name, apiKey, temperature, baseUrl, httpClientBuilder);
                case DEBUG ->
                        new DebugAiProvider();
            };

            this.delegate = model;
            return model;
        }

        @Override
        public ChatResponse chat(List<dev.langchain4j.data.message.ChatMessage> messages) {
            dev.langchain4j.model.chat.ChatModel model = delegate;
            if (model == null) {
                model = getOrCreateDelegate();
            }
            try {
                return model.chat(messages);
            } catch (LangChain4jException | UncheckedIOException e) {
                // Throwing an unchecked exception, because we can't add it to the method signature of `chat`, because it overrides the interface in langchain4j.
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

        @Override
        public TokenEstimator getTokenizer() {
            return tokenEstimator;
        }

        @Override
        public LlmProviderType getLlmProviderType() {
            return providerType;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public int getContextWindowSize() {
            return contextWindowSize;
        }
    }
}

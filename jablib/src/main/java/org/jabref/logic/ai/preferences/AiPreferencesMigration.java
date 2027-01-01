package org.jabref.logic.ai.preferences;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.jabref.logic.ai.AiNamingUtils;
import org.jabref.logic.ai.chatting.PredefinedChatModelUtil;
import org.jabref.logic.preferences.JabRefCliPreferences;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.ai.llm.PredefinedChatModel;

import org.jspecify.annotations.Nullable;

/// Migrates legacy single-provider AI preferences into [LlmProvider] and [AiAgent] series entries.
///
/// New installations (where no legacy AI configuration or API keys exist) remain empty (`0` providers, `0` agents).
public final class AiPreferencesMigration {
    public static final String AI_PROFILES_MIGRATED = "aiProfilesMigrated";

    static final String AI_PROVIDER_ID = "aiProviderId";
    static final String AI_AGENT_ID = "aiAgentId";
    static final String AI_DEFAULT_AGENT_ID = "aiDefaultAgentId";

    static final String LEGACY_AI_ENABLED = "aiEnabled";
    static final String LEGACY_AI_PROVIDER = "aiProvider";
    static final String LEGACY_AI_CUSTOMIZE_SETTINGS = "aiCustomizeSettings";
    static final String LEGACY_AI_ENABLE_DEBUG_PROVIDER = "aiEnableDebugProvider";
    static final String LEGACY_AI_TEMPERATURE = "aiTemperature";
    static final String LEGACY_AI_CONTEXT_WINDOW_SIZE = "aiMessageWindowSize";
    static final String LEGACY_AI_RAG_MAX_RESULTS_COUNT = "aiRagMaxResultsCount";
    static final String LEGACY_AI_RAG_MIN_SCORE = "aiRagMinScore";
    static final String LEGACY_AI_EMBEDDING_MODEL = "aiEmbeddingModel";
    static final String LEGACY_AI_ANSWER_ENGINE_KIND = "aiAnswerEngineKind";
    static final String AI_RESPONSE_ENGINE_KIND = "aiResponseEngineKind";
    static final String LEGACY_AI_DOCUMENT_SPLITTER_CHUNK_SIZE = "aiDocumentSplitterChunkSize";
    static final String LEGACY_AI_DOCUMENT_SPLITTER_OVERLAP_SIZE = "aiDocumentSplitterOverlapSize";
    static final String LEGACY_AI_CHATTING_SYSTEM_MESSAGE_TEMPLATE = "aiChattingSystemMessageTemplate";

    static final String LEGACY_OPEN_AI_CHAT_MODEL = "aiOpenAiChatModel";
    static final String LEGACY_MISTRAL_AI_CHAT_MODEL = "aiMistralAiChatModel";
    static final String LEGACY_GEMINI_CHAT_MODEL = "aiGeminiChatModel";
    static final String LEGACY_ANTHROPIC_CHAT_MODEL = "aiAnthropicChatModel";
    static final String LEGACY_HUGGING_FACE_CHAT_MODEL = "aiHuggingFaceChatModel";

    static final String LEGACY_OPEN_AI_API_BASE_URL = "aiOpenAiApiBaseUrl";
    static final String LEGACY_MISTRAL_AI_API_BASE_URL = "aiMistralAiApiBaseUrl";
    static final String LEGACY_GEMINI_API_BASE_URL = "aiGeminiApiBaseUrl";
    static final String LEGACY_ANTHROPIC_API_BASE_URL = "aiAnthropicApiBaseUrl";
    static final String LEGACY_HUGGING_FACE_API_BASE_URL = "aiHuggingFaceApiBaseUrl";

    private static final List<LlmProviderType> LEGACY_CLOUD_PROVIDERS = List.of(
            LlmProviderType.OPEN_AI,
            LlmProviderType.ANTHROPIC,
            LlmProviderType.MISTRAL_AI,
            LlmProviderType.GEMINI,
            LlmProviderType.HUGGING_FACE
    );

    private static final List<String> LEGACY_MARKER_KEYS = List.of(
            LEGACY_AI_ENABLED,
            LEGACY_AI_PROVIDER,
            LEGACY_AI_CUSTOMIZE_SETTINGS,
            LEGACY_AI_ENABLE_DEBUG_PROVIDER,
            LEGACY_OPEN_AI_CHAT_MODEL,
            LEGACY_MISTRAL_AI_CHAT_MODEL,
            LEGACY_GEMINI_CHAT_MODEL,
            LEGACY_ANTHROPIC_CHAT_MODEL,
            LEGACY_HUGGING_FACE_CHAT_MODEL,
            LEGACY_OPEN_AI_API_BASE_URL,
            LEGACY_MISTRAL_AI_API_BASE_URL,
            LEGACY_GEMINI_API_BASE_URL,
            LEGACY_ANTHROPIC_API_BASE_URL,
            LEGACY_HUGGING_FACE_API_BASE_URL
    );

    private AiPreferencesMigration() {
    }

    private static void migrateLegacyAiResponseEngineKind(JabRefCliPreferences preferences, AiPreferences defaultValues) {
        if (!preferences.hasKey(AI_RESPONSE_ENGINE_KIND) && preferences.hasKey(LEGACY_AI_ANSWER_ENGINE_KIND)) {
            preferences.put(AI_RESPONSE_ENGINE_KIND, preferences.get(LEGACY_AI_ANSWER_ENGINE_KIND, defaultValues.getResponseEngineKind().name()));
        }
    }

    private static void migrateEmbeddingModelName(JabRefCliPreferences preferences, AiPreferences defaultValues) {
        String currentModel = preferences.get(LEGACY_AI_EMBEDDING_MODEL, "");
        if ("SENTENCE_TRANSFORMERS_ALL_MINILM_L12_V2".equalsIgnoreCase(currentModel)) {
            preferences.put(LEGACY_AI_EMBEDDING_MODEL, "sentence-transformers/all-MiniLM-L12-v2");
        } else if ("SENTENCE_TRANSFORMERS_ALL_MINILM_L6_V2".equalsIgnoreCase(currentModel)) {
            preferences.put(LEGACY_AI_EMBEDDING_MODEL, "sentence-transformers/all-MiniLM-L6-v2");
        } else if (StringUtil.isNotBlank(currentModel) && !currentModel.contains("/")) {
            preferences.put(LEGACY_AI_EMBEDDING_MODEL, defaultValues.getEmbeddingModel());
        }
    }

    public static void migrate(
            JabRefCliPreferences preferences,
            Function<LlmProviderType, String> legacyApiKeyReader,
            BiConsumer<Map<String, String>, List<LlmProviderType>> migratedKeysConsumer
    ) {
        migrate(preferences, AiPreferences.getDefault(), legacyApiKeyReader, migratedKeysConsumer);
    }

    public static void migrate(
            JabRefCliPreferences preferences,
            AiPreferences defaultValues,
            Function<LlmProviderType, String> legacyApiKeyReader,
            BiConsumer<Map<String, String>, List<LlmProviderType>> migratedKeysConsumer
    ) {
        migrateLegacyAiResponseEngineKind(preferences, defaultValues);
        migrateEmbeddingModelName(preferences, defaultValues);

        if (preferences.getBoolean(AI_PROFILES_MIGRATED, false)) {
            return;
        }

        // Already populated with new profile keys -> mark migrated without overwriting
        if (preferences.hasKey(AI_PROVIDER_ID + "0")
                || preferences.hasKey(AI_AGENT_ID + "0")) {
            preferences.putBoolean(AI_PROFILES_MIGRATED, true);
            return;
        }

        boolean hasAnyLegacyKey = LEGACY_MARKER_KEYS.stream().anyMatch(preferences::hasKey);
        if (!hasAnyLegacyKey) {
            preferences.putBoolean(AI_PROFILES_MIGRATED, true);
            return;
        }

        boolean aiEnabled = preferences.getBoolean(LEGACY_AI_ENABLED, false);
        boolean customizeExpert = preferences.getBoolean(LEGACY_AI_CUSTOMIZE_SETTINGS, false);
        boolean enableDebug = customizeExpert && preferences.getBoolean(LEGACY_AI_ENABLE_DEBUG_PROVIDER, false);
        LlmProviderType selectedProvider = LlmProviderType.safeValueOf(
                preferences.get(LEGACY_AI_PROVIDER, LlmProviderType.OPEN_AI.name()));

        @Nullable Double effectiveTemperature = customizeExpert
                                                ? parseTemperature(preferences.get(LEGACY_AI_TEMPERATURE, Double.toString(AiDefaultExpertSettings.TEMPERATURE)))
                                                : null;
        int effectiveRagMaxResults = customizeExpert
                                     ? preferences.getInt(LEGACY_AI_RAG_MAX_RESULTS_COUNT, AiDefaultExpertSettings.RAG_MAX_RESULTS_COUNT)
                                     : AiDefaultExpertSettings.RAG_MAX_RESULTS_COUNT;
        double effectiveRagMinScore = customizeExpert
                                      ? preferences.getDouble(LEGACY_AI_RAG_MIN_SCORE, AiDefaultExpertSettings.RAG_MIN_SCORE)
                                      : AiDefaultExpertSettings.RAG_MIN_SCORE;
        String systemPrompt = preferences.get(
                LEGACY_AI_CHATTING_SYSTEM_MESSAGE_TEMPLATE,
                AiDefaultTemplates.CHATTING_SYSTEM_MESSAGE_TEMPLATE);

        List<LlmProvider> migratedProviders = new ArrayList<>();
        List<AiAgent> migratedAgents = new ArrayList<>();
        Map<String, String> migratedApiKeys = new LinkedHashMap<>();
        List<LlmProviderType> legacyProvidersWithKeys = new ArrayList<>();
        String defaultAgentId = "";

        for (LlmProviderType legacyProvider : LEGACY_CLOUD_PROVIDERS) {
            String apiKey = legacyApiKeyReader.apply(legacyProvider);
            if (StringUtil.isNotBlank(apiKey)) {
                legacyProvidersWithKeys.add(legacyProvider);
            }

            String storedBaseUrl = preferences.get(legacyBaseUrlKey(legacyProvider), legacyProvider.getApiUrl());
            String effectiveBaseUrl = customizeExpert && StringUtil.isNotBlank(storedBaseUrl)
                                      ? storedBaseUrl
                                      : legacyProvider.getApiUrl();
            boolean hasCustomUrl = customizeExpert
                    && StringUtil.isNotBlank(effectiveBaseUrl)
                    && !effectiveBaseUrl.equals(legacyProvider.getApiUrl());
            boolean isSelectedWhileEnabled = aiEnabled && !enableDebug && selectedProvider == legacyProvider;

            if (StringUtil.isBlank(apiKey) && !hasCustomUrl && !isSelectedWhileEnabled) {
                continue;
            }

            LlmProviderType targetType = (legacyProvider == LlmProviderType.OPEN_AI && hasCustomUrl)
                                         ? LlmProviderType.OPEN_AI_COMPATIBLE
                                         : legacyProvider;
            String providerLabel = AiNamingUtils.getDisplayName(targetType);
            LlmProvider provider = new LlmProvider(providerLabel, targetType, effectiveBaseUrl);
            migratedProviders.add(provider);

            if (StringUtil.isNotBlank(apiKey)) {
                migratedApiKeys.put(provider.id(), apiKey.trim());
            }

            String modelName = preferences.get(legacyModelKey(legacyProvider), defaultLegacyModel(legacyProvider));
            int defaultWindow = PredefinedChatModelUtil.getContextWindowSize(legacyProvider, modelName);
            int effectiveContextWindow = customizeExpert
                                         ? preferences.getInt(LEGACY_AI_CONTEXT_WINDOW_SIZE, defaultWindow)
                                         : defaultWindow;
            String agentName = StringUtil.isBlank(modelName)
                               ? providerLabel
                               : providerLabel + " (" + modelName + ")";

            AiAgent agent = new AiAgent(
                    agentName,
                    provider.id(),
                    modelName,
                    systemPrompt,
                    effectiveTemperature,
                    effectiveContextWindow,
                    effectiveRagMaxResults,
                    effectiveRagMinScore
            );
            migratedAgents.add(agent);

            if (selectedProvider == legacyProvider || defaultAgentId.isEmpty()) {
                defaultAgentId = agent.id();
            }
        }

        if (enableDebug) {
            String debugLabel = AiNamingUtils.getDisplayName(LlmProviderType.DEBUG);
            LlmProvider debugProvider = new LlmProvider(debugLabel, LlmProviderType.DEBUG, "");
            migratedProviders.add(debugProvider);

            int debugContextWindow = customizeExpert
                                     ? preferences.getInt(LEGACY_AI_CONTEXT_WINDOW_SIZE, PredefinedChatModel.DEBUG.getContextWindowSize())
                                     : PredefinedChatModel.DEBUG.getContextWindowSize();

            AiAgent debugAgent = new AiAgent(
                    debugLabel,
                    debugProvider.id(),
                    PredefinedChatModel.DEBUG.getName(),
                    systemPrompt,
                    effectiveTemperature,
                    debugContextWindow,
                    effectiveRagMaxResults,
                    effectiveRagMinScore
            );
            migratedAgents.add(debugAgent);
            defaultAgentId = debugAgent.id();
        }

        // When legacy customizeExpertSettings was false, dormant expert values were ignored at runtime;
        // reset them to defaults now that the checkbox no longer exists.
        if (!customizeExpert) {
            if (preferences.hasKey(LEGACY_AI_EMBEDDING_MODEL)) {
                preferences.put(LEGACY_AI_EMBEDDING_MODEL, AiDefaultExpertSettings.EMBEDDING_MODEL);
            }
            if (preferences.hasKey(LEGACY_AI_DOCUMENT_SPLITTER_CHUNK_SIZE)) {
                preferences.putInt(LEGACY_AI_DOCUMENT_SPLITTER_CHUNK_SIZE, AiDefaultExpertSettings.DOCUMENT_SPLITTER_CHUNK_SIZE);
            }
            if (preferences.hasKey(LEGACY_AI_DOCUMENT_SPLITTER_OVERLAP_SIZE)) {
                preferences.putInt(LEGACY_AI_DOCUMENT_SPLITTER_OVERLAP_SIZE, AiDefaultExpertSettings.DOCUMENT_SPLITTER_OVERLAP_SIZE);
            }
        }

        if (!migratedProviders.isEmpty()) {
            preferences.storeAiProviders(migratedProviders);
        }
        if (!migratedAgents.isEmpty()) {
            preferences.storeAiAgents(migratedAgents);
        }
        if (StringUtil.isNotBlank(defaultAgentId)) {
            preferences.put(AI_DEFAULT_AGENT_ID, defaultAgentId);
        }

        if (!migratedApiKeys.isEmpty() || !legacyProvidersWithKeys.isEmpty()) {
            migratedKeysConsumer.accept(migratedApiKeys, legacyProvidersWithKeys);
        }

        preferences.putBoolean(AI_PROFILES_MIGRATED, true);
    }

    private static @Nullable Double parseTemperature(String raw) {
        if (StringUtil.isBlank(raw)) {
            return null;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException _) {
            return AiDefaultExpertSettings.TEMPERATURE;
        }
    }

    private static String legacyModelKey(LlmProviderType provider) {
        return switch (provider) {
            case OPEN_AI,
                 OPEN_AI_COMPATIBLE ->
                    LEGACY_OPEN_AI_CHAT_MODEL;
            case MISTRAL_AI ->
                    LEGACY_MISTRAL_AI_CHAT_MODEL;
            case GEMINI ->
                    LEGACY_GEMINI_CHAT_MODEL;
            case ANTHROPIC ->
                    LEGACY_ANTHROPIC_CHAT_MODEL;
            case HUGGING_FACE ->
                    LEGACY_HUGGING_FACE_CHAT_MODEL;
            case DEBUG ->
                    "";
        };
    }

    private static String legacyBaseUrlKey(LlmProviderType provider) {
        return switch (provider) {
            case OPEN_AI,
                 OPEN_AI_COMPATIBLE ->
                    LEGACY_OPEN_AI_API_BASE_URL;
            case MISTRAL_AI ->
                    LEGACY_MISTRAL_AI_API_BASE_URL;
            case GEMINI ->
                    LEGACY_GEMINI_API_BASE_URL;
            case ANTHROPIC ->
                    LEGACY_ANTHROPIC_API_BASE_URL;
            case HUGGING_FACE ->
                    LEGACY_HUGGING_FACE_API_BASE_URL;
            case DEBUG ->
                    "";
        };
    }

    private static String defaultLegacyModel(LlmProviderType provider) {
        return switch (provider) {
            case OPEN_AI,
                 OPEN_AI_COMPATIBLE ->
                    PredefinedChatModel.GPT_6_2_SOL.getName();
            case MISTRAL_AI ->
                    PredefinedChatModel.MISTRAL_MEDIUM_LATEST.getName();
            case GEMINI ->
                    PredefinedChatModel.GEMINI_3_5_FLASH.getName();
            case ANTHROPIC ->
                    PredefinedChatModel.CLAUDE_SONNET_5_6.getName();
            case HUGGING_FACE ->
                    PredefinedChatModel.BLANK_HUGGING_FACE.getName();
            case DEBUG ->
                    PredefinedChatModel.DEBUG.getName();
        };
    }
}

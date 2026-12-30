package org.jabref.logic.ai.models;

import java.util.List;

import org.jabref.logic.ai.AiNamingUtils;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.model.ai.llm.LlmProviderType;

/// Background task for fetching AI models from a provider's API.
public class FetchAiModelsBackgroundTask extends BackgroundTask<List<String>> {

    private final AiModelService aiModelService;
    private final LlmProviderType providerType;
    private final String apiBaseUrl;
    private final String apiKey;

    public FetchAiModelsBackgroundTask(AiModelService aiModelService, LlmProviderType providerType, String apiBaseUrl, String apiKey) {
        this.aiModelService = aiModelService;
        this.providerType = providerType;
        this.apiBaseUrl = apiBaseUrl;
        this.apiKey = apiKey;

        configure();
    }

    private void configure() {
        showToUser(false);
        titleProperty().set(Localization.lang("Fetching models for %0", AiNamingUtils.getDisplayName(providerType)));
        willBeRecoveredAutomatically(true);
    }

    @Override
    public List<String> call() {
        return aiModelService.getAvailableModels(
                providerType,
                apiBaseUrl,
                apiKey
        );
    }
}

package org.jabref.logic.ai.models;

import org.jabref.logic.net.URLDownload;
import org.jabref.model.ai.llm.AiProvider;

import org.jspecify.annotations.NullMarked;

/// Model provider for OpenAI-compatible APIs.
/// Fetches available models from the /v1/models endpoint.
/// Mistral provides an OpenAI-compatible API, so this works for Mistral as well.
@NullMarked
public class OpenAiCompatibleModelProvider extends AbstractModelsEndpointProvider {

    @Override
    protected void addAuthHeaders(URLDownload urlDownload, String apiKey) {
        urlDownload.addHeader("Authorization", "Bearer " + apiKey);
    }

    @Override
    public boolean supports(AiProvider aiProvider) {
        return aiProvider == AiProvider.OPEN_AI || aiProvider == AiProvider.MISTRAL_AI;
    }
}

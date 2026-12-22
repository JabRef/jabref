package org.jabref.logic.ai.models;

import org.jabref.logic.net.URLDownload;
import org.jabref.model.ai.llm.AiProvider;

import org.jspecify.annotations.NullMarked;

/// Model provider for Anthropic's API.
/// Fetches available models from the /v1/models endpoint.
@NullMarked
public class AnthropicModelProvider extends AbstractModelsEndpointProvider {

    private static final String ANTHROPIC_VERSION = "2023-06-01";

    @Override
    protected void addAuthHeaders(URLDownload urlDownload, String apiKey) {
        urlDownload.addHeader("x-api-key", apiKey);
        urlDownload.addHeader("anthropic-version", ANTHROPIC_VERSION);
    }

    @Override
    public boolean supports(AiProvider aiProvider) {
        return aiProvider == AiProvider.ANTHROPIC;
    }
}

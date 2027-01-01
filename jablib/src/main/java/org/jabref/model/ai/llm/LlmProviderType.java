package org.jabref.model.ai.llm;

import java.io.Serializable;

import org.jabref.model.ai.AiDefaultEnums;

public enum LlmProviderType implements Serializable {
    // [impl->req~ai.llms.providers.openai~1]
    OPEN_AI("https://api.openai.com/v1", "https://openai.com/policies/privacy-policy/", true, true, true, true),
    // [impl->req~ai.llms.providers.anthropic~1]
    ANTHROPIC("https://api.anthropic.com/v1", "https://www.anthropic.com/legal/privacy", true, true, true, true),
    // [impl->req~ai.llms.providers.mistral~1]
    MISTRAL_AI("https://api.mistral.ai/v1", "https://mistral.ai/terms/#privacy-policy", true, true, true, true),
    // [impl->req~ai.llms.providers.huggingface~1]
    HUGGING_FACE("https://router.huggingface.co/v1", "https://huggingface.co/privacy", false, true, true, true),
    // [impl->req~ai.llms.providers.gemini~1]
    GEMINI("https://generativelanguage.googleapis.com/v1beta/", "https://ai.google.dev/gemini-api/terms", false, true, true, true),
    // [impl->req~ai.llms.custom.openai-compatible~1]
    OPEN_AI_COMPATIBLE("http://localhost:11434/v1", "", true, true, false, true),
    // [impl->req~ai.llms.providers.debug~1]
    DEBUG("http://localhost", "", false, false, false, false);

    private final String apiUrl;
    private final String privacyPolicyUrl;
    private final boolean supportsCustomApiBaseUrl;
    private final boolean supportsApiKey;
    private final boolean requiresApiKey;
    private final boolean supportsConnectionTest;

    LlmProviderType(
            String apiUrl,
            String privacyPolicyUrl,
            boolean supportsCustomApiBaseUrl,
            boolean supportsApiKey,
            boolean requiresApiKey,
            boolean supportsConnectionTest
    ) {
        this.apiUrl = apiUrl;
        this.privacyPolicyUrl = privacyPolicyUrl;
        this.supportsCustomApiBaseUrl = supportsCustomApiBaseUrl;
        this.supportsApiKey = supportsApiKey;
        this.requiresApiKey = requiresApiKey;
        this.supportsConnectionTest = supportsConnectionTest;
    }

    public String getApiUrl() {
        return apiUrl;
    }

    public String getPrivacyPolicyUrl() {
        return privacyPolicyUrl;
    }

    public boolean supportsCustomApiBaseUrl() {
        return supportsCustomApiBaseUrl;
    }

    public boolean supportsApiKey() {
        return supportsApiKey;
    }

    public boolean requiresApiKey() {
        return requiresApiKey;
    }

    public boolean supportsConnectionTest() {
        return supportsConnectionTest;
    }

    public static LlmProviderType safeValueOf(String name) {
        try {
            return LlmProviderType.valueOf(name);
        } catch (IllegalArgumentException _) {
            return AiDefaultEnums.LLM_PROVIDER_TYPE;
        }
    }
}

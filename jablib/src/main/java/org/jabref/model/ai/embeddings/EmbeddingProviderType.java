package org.jabref.model.ai.embeddings;

import org.jabref.model.ai.AiDefaultEnums;

public enum EmbeddingProviderType {
    LOCAL(false, false, false);

    private final boolean supportsCustomApiBaseUrl;
    private final boolean supportsApiKey;
    private final boolean supportsConnectionTest;

    EmbeddingProviderType(boolean supportsCustomApiBaseUrl, boolean supportsApiKey, boolean supportsConnectionTest) {
        this.supportsCustomApiBaseUrl = supportsCustomApiBaseUrl;
        this.supportsApiKey = supportsApiKey;
        this.supportsConnectionTest = supportsConnectionTest;
    }

    public boolean supportsCustomApiBaseUrl() {
        return supportsCustomApiBaseUrl;
    }

    public boolean supportsApiKey() {
        return supportsApiKey;
    }

    public boolean supportsConnectionTest() {
        return supportsConnectionTest;
    }

    public static EmbeddingProviderType safeValueOf(String name) {
        try {
            return EmbeddingProviderType.valueOf(name);
        } catch (IllegalArgumentException _) {
            return AiDefaultEnums.EMBEDDING_PROVIDER_TYPE;
        }
    }
}

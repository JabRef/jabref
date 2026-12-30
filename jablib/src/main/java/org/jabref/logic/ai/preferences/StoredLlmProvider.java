package org.jabref.logic.ai.preferences;

import org.jabref.model.ai.llm.LlmProviderType;

import io.github.thibaultmeyer.cuid.CUID;

/// Persisted configuration snapshot of a user-defined LLM provider in [AiPreferences].
///
/// The API key is stored separately in the system keyring keyed by [#id].
public record StoredLlmProvider(
        String id,
        String label,
        LlmProviderType type,
        String apiBaseUrl
) {
    private static final int ID_LENGTH = 12;

    public StoredLlmProvider(String label, LlmProviderType type, String apiBaseUrl) {
        this(newId(), label, type, apiBaseUrl);
    }

    public static String newId() {
        return CUID.randomCUID2(ID_LENGTH).toString();
    }
}

package org.jabref.model.ai;

import org.jabref.model.ai.llm.LlmProviderType;

import io.github.thibaultmeyer.cuid.CUID;
import org.jspecify.annotations.NullMarked;

/// Configuration of a user-defined LLM provider.
///
/// The API key is stored separately in the system keyring keyed by [#id].
@NullMarked
public record LlmProvider(
        String id,
        String label,
        LlmProviderType type,
        String apiBaseUrl
) {
    private static final int ID_LENGTH = 12;

    public LlmProvider(String label, LlmProviderType type, String apiBaseUrl) {
        this(newId(), label, type, apiBaseUrl);
    }

    public static String newId() {
        return CUID.randomCUID2(ID_LENGTH).toString();
    }
}

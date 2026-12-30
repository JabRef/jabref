package org.jabref.logic.ai.preferences;

import io.github.thibaultmeyer.cuid.CUID;
import org.jspecify.annotations.Nullable;

/// Persisted configuration snapshot of a user-defined AI agent in [AiPreferences].
public record StoredAiAgent(
        String id,
        String name,
        String providerId,
        String chatModel,
        String systemPrompt,
        @Nullable Double temperature,
        int contextWindowSize,
        int ragMaxResultsCount,
        double ragMinScore
) {
    private static final int ID_LENGTH = 12;

    public StoredAiAgent(
            String name,
            String providerId,
            String chatModel,
            String systemPrompt,
            @Nullable Double temperature,
            int contextWindowSize,
            int ragMaxResultsCount,
            double ragMinScore
    ) {
        this(newId(), name, providerId, chatModel, systemPrompt, temperature, contextWindowSize, ragMaxResultsCount, ragMinScore);
    }

    public static String newId() {
        return CUID.randomCUID2(ID_LENGTH).toString();
    }
}

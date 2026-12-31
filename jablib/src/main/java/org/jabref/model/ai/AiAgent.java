package org.jabref.model.ai;

import io.github.thibaultmeyer.cuid.CUID;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Configuration of a user-defined AI agent referencing an [LlmProvider] by [#providerId].
@NullMarked
public record AiAgent(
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

    public AiAgent(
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

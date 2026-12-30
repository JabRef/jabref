package org.jabref.logic.ai.chatting;

import java.util.Arrays;
import java.util.List;

import org.jabref.logic.ai.preferences.AiDefaultExpertSettings;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.ai.llm.PredefinedChatModel;

public class PredefinedChatModelUtil {
    public static List<String> getAvailableModels(LlmProviderType llmProviderType) {
        return Arrays.stream(PredefinedChatModel.values())
                     .filter(model -> model.getLlmProviderType() == llmProviderType && !model.getName().isEmpty())
                     .map(PredefinedChatModel::getName)
                     .toList();
    }

    public static int getContextWindowSize(LlmProviderType llmProviderType, String modelName) {
        return Arrays.stream(PredefinedChatModel.values())
                     .filter(model -> model.getLlmProviderType() == llmProviderType && model.getName().equals(modelName))
                     .map(PredefinedChatModel::getContextWindowSize)
                     .findFirst()
                     .orElse(AiDefaultExpertSettings.CONTEXT_WINDOW_SIZE);
    }
}

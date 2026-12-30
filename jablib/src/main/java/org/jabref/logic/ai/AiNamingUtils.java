package org.jabref.logic.ai;

import org.jabref.logic.l10n.Localization;
import org.jabref.model.ai.chatting.ChatMessage;
import org.jabref.model.ai.embeddings.EmbeddingProviderType;
import org.jabref.model.ai.embeddings.EmbeddingSimilarityMetric;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.ai.pipeline.DocumentSplitterKind;
import org.jabref.model.ai.pipeline.ResponseEngineKind;
import org.jabref.model.ai.summarization.SummarizatorKind;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

public final class AiNamingUtils {
    private AiNamingUtils() {
    }

    public static String getDisplayName(LlmProviderType providerType) {
        return switch (providerType) {
            case OPEN_AI ->
                    "OpenAI";
            case MISTRAL_AI ->
                    "Mistral AI";
            case GEMINI ->
                    "Gemini";
            case ANTHROPIC ->
                    "Anthropic";
            case HUGGING_FACE ->
                    "Hugging Face";
            case OPEN_AI_COMPATIBLE ->
                    Localization.lang("OpenAI compatible");
            case DEBUG ->
                    Localization.lang("Debug");
        };
    }

    public static String getDisplayName(EmbeddingProviderType providerType) {
        return switch (providerType) {
            case LOCAL ->
                    Localization.lang("Local");
        };
    }

    public static String getDisplayName(ResponseEngineKind kind) {
        return switch (kind) {
            case EMBEDDINGS_SEARCH ->
                    Localization.lang("Embeddings Search");
            case FULL_DOCUMENT ->
                    Localization.lang("Full Document");
        };
    }

    public static String getDisplayName(DocumentSplitterKind kind) {
        return switch (kind) {
            case SLIDING_WINDOW ->
                    Localization.lang("Sliding Window");
        };
    }

    public static String getDisplayName(SummarizatorKind kind) {
        return switch (kind) {
            case CHUNKED ->
                    Localization.lang("Chunked");
            case FULL_DOCUMENT ->
                    Localization.lang("Full Document");
        };
    }

    public static String getDisplayName(TokenEstimatorKind kind) {
        return switch (kind) {
            case AVERAGE ->
                    Localization.lang("Average");
            case WORDS ->
                    Localization.lang("Words");
            case CHARS ->
                    Localization.lang("Characters");
            case MAX ->
                    Localization.lang("Max");
            case MIN ->
                    Localization.lang("Min");
        };
    }

    public static String getDisplayName(EmbeddingSimilarityMetric metric) {
        return switch (metric) {
            case COSINE_SIMILARITY ->
                    Localization.lang("Cosine Similarity");
        };
    }

    public static String getDisplayName(ChatMessage.Role role) {
        return switch (role) {
            case SYSTEM ->
                    Localization.lang("System");
            case USER ->
                    Localization.lang("User");
            case AI ->
                    Localization.lang("AI");
            case ERROR ->
                    Localization.lang("Error");
        };
    }
}

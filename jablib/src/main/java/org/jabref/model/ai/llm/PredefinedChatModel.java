package org.jabref.model.ai.llm;

public enum PredefinedChatModel {
    // OpenAI
    GPT_6_3_ASTRA(LlmProviderType.OPEN_AI, "gpt-6.3-astra", 1050000),
    GPT_6_2_SOL(LlmProviderType.OPEN_AI, "gpt-6.2-sol", 1050000),
    GPT_6_1_TERRA(LlmProviderType.OPEN_AI, "gpt-6.1-terra", 1050000),
    GPT_6_LUNA(LlmProviderType.OPEN_AI, "gpt-6-luna", 1050000),
    GPT_5_5_PRO(LlmProviderType.OPEN_AI, "gpt-5.5-pro", 1050000),
    GPT_5_5(LlmProviderType.OPEN_AI, "gpt-5.5", 1050000),
    GPT_5_4_PRO(LlmProviderType.OPEN_AI, "gpt-5.4-pro", 1050000),
    GPT_5_4(LlmProviderType.OPEN_AI, "gpt-5.4", 1050000),
    GPT_5_4_MINI(LlmProviderType.OPEN_AI, "gpt-5.4-mini", 400000),

    // Mistral AI
    MISTRAL_LARGE_LATEST(LlmProviderType.MISTRAL_AI, "mistral-large-latest", 1000000),
    MISTRAL_MEDIUM_LATEST(LlmProviderType.MISTRAL_AI, "mistral-medium-latest", 262144),
    MISTRAL_SMALL_LATEST(LlmProviderType.MISTRAL_AI, "mistral-small-latest", 262144),
    MISTRAL_LARGE_3(LlmProviderType.MISTRAL_AI, "mistral-large-3", 128000),
    MISTRAL_SMALL_4(LlmProviderType.MISTRAL_AI, "mistral-small-4", 128000),
    MISTRAL_MEDIUM_3_5(LlmProviderType.MISTRAL_AI, "mistral-medium-3.5", 128000),

    // Gemini
    GEMINI_3_8_FLASH(LlmProviderType.GEMINI, "gemini-3.8-flash", 1048576),
    GEMINI_3_5_FLASH(LlmProviderType.GEMINI, "gemini-3.5-flash", 2097152),
    GEMINI_3_5_FLASH_LITE(LlmProviderType.GEMINI, "gemini-3.5-flash-lite", 1048576),
    GEMINI_3_1_PRO(LlmProviderType.GEMINI, "gemini-3.1-pro", 2097152),
    GEMINI_3_PRO(LlmProviderType.GEMINI, "gemini-3-pro", 2097152),
    GEMINI_3_FLASH(LlmProviderType.GEMINI, "gemini-3-flash", 1048576),
    GEMINI_2_5_PRO(LlmProviderType.GEMINI, "gemini-2.5-pro", 2097152),
    GEMINI_2_5_FLASH(LlmProviderType.GEMINI, "gemini-2.5-flash", 1048576),

    // Anthropic
    CLAUDE_OPUS_5_6(LlmProviderType.ANTHROPIC, "claude-opus-5-6", 200000),
    CLAUDE_SONNET_5_6(LlmProviderType.ANTHROPIC, "claude-sonnet-5-6", 200000),
    CLAUDE_HAIKU_5_5(LlmProviderType.ANTHROPIC, "claude-haiku-5-5", 200000),
    CLAUDE_FABLE_5_2(LlmProviderType.ANTHROPIC, "claude-fable-5-2", 200000),
    CLAUDE_OPUS_5(LlmProviderType.ANTHROPIC, "claude-opus-5", 200000),
    CLAUDE_SONNET_5(LlmProviderType.ANTHROPIC, "claude-sonnet-5", 200000),
    CLAUDE_OPUS_4_6(LlmProviderType.ANTHROPIC, "claude-opus-4-6", 200000),
    CLAUDE_SONNET_4_6(LlmProviderType.ANTHROPIC, "claude-sonnet-4-6", 200000),
    CLAUDE_HAIKU_4_5(LlmProviderType.ANTHROPIC, "claude-haiku-4-5-20251001", 200000),
    CLAUDE_SONNET_4_5(LlmProviderType.ANTHROPIC, "claude-sonnet-4-5-20250929", 200000),
    CLAUDE_OPUS_4_5(LlmProviderType.ANTHROPIC, "claude-opus-4-5-20251101", 200000),

    // Dummy variant for Hugging Face models.
    // Blank entry is used for cases where the model name is not specified.
    BLANK_HUGGING_FACE(LlmProviderType.HUGGING_FACE, "", 0),
    DEBUG(LlmProviderType.DEBUG, "debug", 128000);

    private final LlmProviderType llmProviderType;
    private final String name;
    private final int contextWindowSize;

    PredefinedChatModel(LlmProviderType llmProviderType, String name, int contextWindowSize) {
        this.llmProviderType = llmProviderType;
        this.name = name;
        this.contextWindowSize = contextWindowSize;
    }

    public LlmProviderType getLlmProviderType() {
        return llmProviderType;
    }

    public String getName() {
        return name;
    }

    public int getContextWindowSize() {
        return contextWindowSize;
    }

    @Override
    public String toString() {
        return llmProviderType.toString() + " " + name;
    }
}

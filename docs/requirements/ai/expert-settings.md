---
parent: AI
grand_parent: Requirements
---

# AI expert settings

Provides advanced configuration options for controlling AI behavior and defaults across the application.

## User can modify AI templates in expert settings
`feat~ai.expert-settings.templates~1`

User needs to adjust the underlying prompt structures to refine AI outputs and behavior patterns.

Needs: impl

## User can modify global AI chat inference parameters
`feat~ai.expert-settings.chat-inference-global~1`

User needs to adjust the underlying settings of the inference to refine AI outputs and behavior patterns.

Needs: req, impl

### Chat inference temperature must be configurable and optional
`req~ai.expert-settings.chat-inference-global.temperature~1`

The user can configure the temperature of chat inference, or leave it unset because not all models support the temperature parameter.

Needs: impl, utest

Covers:

- feat~ai.expert-settings.chat-inference-global~1

## User can modify global RAG parameters
`feat~ai.expert-settings.rag-global~1`

User needs to adjust the RAG parameters to refine AI outputs.

Needs: impl

## User can modify local AI summarization parameters
`feat~ai.expert-settings.summarization-local~1`

User needs to adjust the underlying prompt structures to refine AI outputs.

Needs: impl

## User can view dynamically discovered embedding model download size
`feat~ai.expert-settings.embedding-model-size~1`

The download size of an embedding model is discovered dynamically at runtime.

Needs: impl

## User can view dynamically discovered embedding model maximum snippet length
`feat~ai.expert-settings.embedding-model-token-limit~1`

The maximum snippet length in tokens for an embedding model is discovered dynamically at runtime.

Needs: impl

<!-- markdownlint-disable-file MD022 -->

---
parent: AI
grand_parent: Requirements
---

# AI profiles
`feat~ai.profiles~1`

Allows users to configure multiple reusable LLM providers and AI agents with distinct models, system prompts, and inference/RAG parameters.

Needs: req, impl

## User can manage multiple named LLM providers
`req~ai.profiles.providers~1`

Users can add, edit, test, and delete named LLM providers, each with its own provider type, API base URL, and keyring-stored API key.

Needs: impl

Covers:

- feat~ai.profiles~1

## User can manage multiple AI agents
`req~ai.profiles.agents~1`

Users can create, edit, test, and delete AI agents referencing an LLM provider, with per-agent chat model, system prompt, temperature, context window size, and RAG parameters.

Needs: impl

Covers:

- feat~ai.profiles~1

## User can select a default AI agent without deletion restrictions
`req~ai.profiles.default-agent~1`

The first added agent becomes the default automatically. Users can switch the default agent or delete any agent without restriction; deleting the default agent promotes the last remaining agent or clears the default.

Needs: impl

Covers:

- feat~ai.profiles~1

## JabRef must gracefully handle having no configured AI agents
`req~ai.profiles.zero-agents~1`

New users start with zero providers and zero agents. When no agent is configured, AI chat and summary views show an informative status pane with a shortcut to AI preferences, and no restart is required after enabling AI.

Needs: impl

Covers:

- feat~ai.profiles~1

## Embedding model configuration is global
`req~ai.profiles.embedding~1`

Embedding provider type, embedding model, maximum chunk size, and document splitter settings are configured globally so changing LLM providers or agents does not invalidate the embedding index.

Needs: impl

Covers:

- feat~ai.profiles~1

<!-- markdownlint-disable-file MD022 -->

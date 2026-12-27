---
parent: AI
grand_parent: Glossary
---

# AI Provider

**Synonyms:** Provider, LLM provider, Model provider

## Meaning

An **AI provider** is a service, platform, or endpoint that hosts and exposes access to Large Language Models (LLMs) or embedding models—typically via an HTTP API.
In AI-related contexts and JabRef's settings, this is commonly shortened to **provider** (for example, OpenAI, Mistral AI, Google Gemini, Hugging Face, or a custom OpenAI-compatible endpoint).

## Delimitation (Scope and Exclusions)

* **Not the same as an AI model:**
  A *model* (such as GPT-4o or Mistral Large) is the neural network that processes prompts and generates outputs; the *AI provider* is the service through which one or more models are accessed.
* **Not the same as a local embedding model:**
  In-process embedding models executed locally inside JabRef do not require an external AI provider service, although remote providers can also supply embedding endpoints.
* **Not the same as a [response engine](response-engine.md):**
  The *response engine* assembles context locally, whereas the *AI provider* supplies the remote (or self-hosted) model inference endpoint.

## Validity

An AI provider configuration is active whenever JabRef's AI features are enabled and configured to send chat, summarization, or parsing requests to an LLM.
Each provider has its own API base URL, authentication requirements (such as an API key), and privacy policy.

## Naming and Uniqueness

* Represented in JabRef by the `AiProvider` enum (for example, `OPEN_AI`, `MISTRAL_AI`, `GEMINI`, `HUGGING_FACE`, and `DEBUG`), alongside support for custom OpenAI-compatible base URLs.
* Uniquely identified by the provider selection together with its API base URL.

## Open Issues / Uncertainties

* Some providers expose OpenAI-compatible APIs under custom base URLs, blurring the boundary between built-in providers and self-hosted or third-party endpoints.

## Related Terms (Cross-References)

[System prompt](system-prompt.md), [Response engine](response-engine.md)

---
parent: AI
grand_parent: Glossary
---

# System Prompt

**Synonyms:** System message, System instruction, Instruction

## Meaning

A **system prompt** is a foundational instruction message included in an AI chat or LLM request to define the model's role, behavior, constraints, and response format.
Unlike user messages, which express specific questions or tasks, the system prompt sets persistent behavioral rules that guide how the LLM interprets context and generates all subsequent responses in the conversation.

## Delimitation (Scope and Exclusions)

* **Not the same as a user prompt:**
  A *user prompt* is the end user's question or request in a chat turn; a *system prompt* frames how the model should behave across the entire interaction.
* **Not the same as retrieved context:**
  Context chunks supplied by a [response engine](response-engine.md) (such as excerpts from a paper) are injected into the prompt as reference material, whereas the *system prompt* specifies instructions and persona.

## Validity

A system prompt applies for the duration of an AI chat session or single-turn LLM call (such as summarization or citation parsing).
Different AI features in JabRef may use distinct system prompts tailored to their specific task (for example, chatting with an entry versus chatting with a group).

## Naming and Uniqueness

* System prompts in JabRef are typically defined as prompt templates (configurable in AI expert settings or feature-specific defaults) and populated with runtime parameters when a request is constructed.

## Related Terms (Cross-References)

[Response engine](response-engine.md), [AI provider](ai-provider.md)

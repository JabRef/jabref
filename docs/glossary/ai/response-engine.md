---
parent: AI
grand_parent: Glossary
---

# Response Engine

**Synonyms:** Answer engine

## Meaning

A **response engine** is the logic component that retrieves and assembles relevant context for a user's question before passing it to an LLM.
In JabRef's RAG (Retrieval-Augmented Generation) pipeline, the response engine determines *which* information from linked documents is supplied to the model—for example, by performing a semantic search over stored [embeddings](embeddings.md) or by supplying the full document text.

## Delimitation (Scope and Exclusions)

* **Not the LLM itself:**
  The LLM generates the natural-language answer; the *response engine* (called `AnswerEngine` in JabRef's codebase) prepares the grounding context that the LLM uses.
* **Not the same as [ingestion](ingestion.md):**
  *Ingestion* preprocesses and indexes documents ahead of time; the *response engine* operates at query time to fetch or select context for a specific question.
* **Not the same as a [system prompt](system-prompt.md):**
  The *system prompt* defines the model's behavioral rules, whereas the *response engine* supplies the factual document content relevant to the query.

## Validity

A response engine is invoked whenever a user submits a question in an AI chat (with a single entry or a group of entries).
JabRef supports multiple response engine strategies (such as embeddings-based search and full-document context), selectable in AI preferences.

## Naming and Uniqueness

* In JabRef's codebase and requirements, this concept is named `AnswerEngine` (with variants such as `EmbeddingsSearchAnswerEngine` and `FullDocumentAnswerEngine` selected via `AnswerEngineKind`).
* Each response engine is uniquely identified by its strategy kind and configured parameters (such as minimum similarity score and maximum retrieved results).

## Open Issues / Uncertainties

* The terms *response engine* and *answer engine* are both used in discussions; JabRef's code and requirements currently use *answer engine*.

## Related Terms (Cross-References)

[Embeddings](embeddings.md), [Ingestion](ingestion.md), [System prompt](system-prompt.md)

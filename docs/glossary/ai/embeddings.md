---
parent: AI
grand_parent: Glossary
---

# Embeddings

**Synonyms:** Embedding vectors, Vector embeddings

## Meaning

**Embeddings** are dense numerical vectors associated with pieces of text that encode their semantic meaning in a high-dimensional vector space, allowing texts with similar meanings to be located close to one another.
In JabRef, generating and storing embeddings always keeps a **pair** together: the embedding vector and the exact source text segment (plus metadata) from which it was derived, so that matching vectors during semantic search can be resolved back to readable text passages.

## Delimitation (Scope and Exclusions)

* **Not a human-readable summary:**
  Embeddings are machine-oriented floating-point vectors used for similarity comparison; they cannot be read directly by users.
* **Not stored without their source text:**
  A standalone vector without its corresponding text segment cannot be used to provide context to an LLM. In JabRef, every stored embedding is paired with its `TextSegment`.
* **Not the same as [ingestion](ingestion.md):**
  *Ingestion* is the end-to-end workflow of parsing, splitting, embedding, and storing; *embeddings* are the resulting vector representations (along with their paired text) produced by that workflow.

## Validity

Embeddings are valid only for the specific embedding model and text chunking configuration that produced them.
If the user switches to a different embedding model (whose vector dimensions or semantic space differ), previously stored embeddings must be cleared and regenerated.

## Naming and Uniqueness

* Stored in JabRef's local `MVStore`-backed embedding store alongside their corresponding text segment and document metadata (such as the file hash).
* Multiple embedding–text pairs typically correspond to a single source file (one pair per text chunk).

## Open Issues / Uncertainties

* Changing the embedding model invalidates existing embeddings and requires re-ingesting affected files.

## Related Terms (Cross-References)

[Ingestion](ingestion.md), [Response engine](response-engine.md)

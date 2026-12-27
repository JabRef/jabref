---
parent: AI
grand_parent: Glossary
---

# Embeddings

**Synonyms:** Embedding vectors, Vector embeddings

## Meaning

**Embeddings** are numerical vectors associated with a piece of text whose purpose is to represent the meaning of the associated text.
In JabRef, generating and storing embeddings always keeps a **pair** together: the embedding vector and the exact source text segment (plus metadata) from which it was derived, so that matching vectors during semantic search can be resolved back to readable text passages.

## Delimitation (Scope and Exclusions)

* **Not a human-readable summary:**
  Embeddings are machine-oriented floating-point vectors used for similarity comparison; they cannot be read directly by users.
* **Not a piece of text:**
  An embedding on its own is purely a numerical vector, not human-readable text.

## Validity

Embeddings are used in the context of JabRef's AI features and are valid only for the specific embedding model and text chunking configuration that produced them.
If the user switches to a different embedding model (whose vector dimensions or semantic space differ), previously stored embeddings must be cleared and regenerated.

## Naming and Uniqueness

Because an embedding on its own is only a vector, storing a sole vector without context is not useful. JabRef therefore stores a record consisting of the embedding, the corresponding piece of text, and metadata (such as a link to the source file). Each embedding is also associated with the file from which its piece of text was taken.

## Open Issues / Uncertainties

* Changing the embedding model invalidates existing embeddings and requires re-ingesting affected files.

## Related Terms (Cross-References)

[Ingestion](ingestion.md), [Response engine](response-engine.md)

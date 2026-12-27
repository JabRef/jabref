---
parent: AI
grand_parent: Glossary
---

# Ingestion

**Synonyms:** Document ingestion, File ingestion

## Meaning

**Ingestion** is the process of preparing a file (typically a linked PDF) for AI-assisted retrieval and semantic search.
In JabRef, a typical ingestion pipeline extracts text from the source file, splits the text into manageable chunks, generates [embeddings](embeddings.md) for each chunk, and stores the resulting chunk–embedding pairs in a local vector store.

## Delimitation (Scope and Exclusions)

* **Not the same as importing:**
  Importing a file into JabRef creates or updates bibliographic metadata in a [library](../library.md), whereas *ingestion* processes the file's full text for AI features.
* **Not the same as summarization or chatting:**
  Summarization and AI chat *consume* ingested data (or full-document text) to produce output for the user; *ingestion* is the prerequisite indexing step.
* **Not the same as indexing:**
  While ingestion and indexing share a similar goal, their methods differ significantly—ingestion is a much longer, multi-stage process typically used only for AI features and to prepare content for consumption by an LLM.
* **Not limited to PDFs in principle:**
  While PDFs are the primary target in JabRef, the ingestion pipeline can process any supported text-bearing file format.

## Validity

Ingestion applies whenever a file is indexed for embeddings-based AI features in JabRef, either:

* **on demand**, when a user initiates an AI chat on an entry or group whose linked files have not yet been ingested, or
* **automatically** in the background, when automatic ingestion is enabled in preferences.

Ingested data becomes stale if the underlying file changes or if the configured embedding model is updated, in which case re-ingestion is required.

## Naming and Uniqueness

* Ingested files are tracked by **file content hash** rather than file path, so moving or renaming a file—or linking the same file across multiple libraries—does not require re-ingestion.
* A file's ingestion state is recorded in JabRef's ingested-documents repository once all of its chunks and [embeddings](embeddings.md) have been stored.

## Open Issues / Uncertainties

* Re-chunking or changing chunk-size settings invalidates previously stored chunks and requires clearing and re-running ingestion.

## Related Terms (Cross-References)

[Embeddings](embeddings.md), [Response engine](response-engine.md)

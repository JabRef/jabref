package org.jabref.logic.ai.preferences;

import org.jabref.model.ai.pipeline.DocumentSplitterKind;
import org.jabref.model.ai.pipeline.ResponseEngineKind;
import org.jabref.model.ai.summarization.SummarizatorKind;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;

/// Default values for AI settings.
public class AiDefaultExpertSettings {
    public static final SummarizatorKind SUMMARIZATOR_KIND = SummarizatorKind.CHUNKED;
    public static final TokenEstimatorKind TOKEN_ESTIMATOR_KIND = TokenEstimatorKind.MAX;
    public static final String EMBEDDING_MODEL = "intfloat/multilingual-e5-small";
    public static final int EMBEDDING_MAX_CHUNK_SIZE = 512;
    public static final double TEMPERATURE = 0.7;
    /// Used for models JabRef does not know, e.g., local ones served by Ollama or Koboldcpp
    public static final int CONTEXT_WINDOW_SIZE = 64 * 1024;

    public static final DocumentSplitterKind DOCUMENT_SPLITTER_KIND = DocumentSplitterKind.SLIDING_WINDOW;
    public static final int DOCUMENT_SPLITTER_CHUNK_SIZE = 300;
    public static final int DOCUMENT_SPLITTER_OVERLAP_SIZE = 100;

    public static final ResponseEngineKind RESPONSE_ENGINE_KIND = ResponseEngineKind.EMBEDDINGS_SEARCH;
    public static final int RAG_MAX_RESULTS_COUNT = 10;
    public static final double RAG_MIN_SCORE = 0.3;
}

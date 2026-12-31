package org.jabref.model.ai;

import java.time.Instant;

import org.jabref.model.ai.llm.LlmProviderType;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.NullMarked;

/// Metadata about the AI model used to produce a particular result.
///
/// This record is passed to all exporter implementations so that outputs can include
/// provenance information (which provider type and model generated the content, and when).
@NullMarked
public record AiMetadata(LlmProviderType llmProviderType, String model, Instant timestamp) {
    @JsonCreator
    public AiMetadata(
            @JsonProperty("llmProviderType") LlmProviderType llmProviderType,
            @JsonProperty("model") String model,
            @JsonProperty("timestamp") Instant timestamp
    ) {
        this.llmProviderType = llmProviderType;
        this.model = model;
        this.timestamp = timestamp;
    }
}

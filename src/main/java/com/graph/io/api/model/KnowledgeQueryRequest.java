package com.graph.io.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "LightRAG query options. Omitted options use LightRAG's configured defaults.")
public record KnowledgeQueryRequest(
    @NotBlank @Schema(example = "Which databases does Atlas use?") String query,
    @Pattern(regexp = "local|global|hybrid|naive|mix|bypass")
        @Schema(
            defaultValue = "mix",
            allowableValues = {"local", "global", "hybrid", "naive", "mix", "bypass"})
        String mode,
    @JsonProperty("top_k") @Positive Integer topK,
    @JsonProperty("chunk_top_k") @Positive Integer chunkTopK,
    @JsonProperty("max_entity_tokens") @Positive Integer maxEntityTokens,
    @JsonProperty("max_relation_tokens") @Positive Integer maxRelationTokens,
    @JsonProperty("max_total_tokens") @Positive Integer maxTotalTokens,
    @JsonProperty("enable_rerank") Boolean enableRerank,
    @JsonProperty("include_references") Boolean includeReferences,
    @JsonProperty("include_chunk_content") Boolean includeChunkContent) {
  public KnowledgeQueryRequest {
    if (mode == null) {
      mode = "mix";
    }
  }
}

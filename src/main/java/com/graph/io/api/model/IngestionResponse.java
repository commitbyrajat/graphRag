package com.graph.io.api.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(
    description = "LightRAG ingestion acknowledgement; poll track_id until documents are processed")
public record IngestionResponse(
    @Schema(example = "success") String status,
    String message,
    @JsonProperty("track_id") @Schema(example = "upload_20261130_170000_abc123") String trackId) {
  public boolean accepted() {
    return ("success".equals(status) || "partial_success".equals(status))
        && trackId != null
        && !trackId.isBlank();
  }
}

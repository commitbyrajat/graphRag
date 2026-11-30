package com.graph.io.api.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TextsIngestionRequest(
    @NotEmpty List<@NotBlank String> texts,
    @JsonProperty("file_sources")
        @Schema(description = "Optional source names; when supplied, provide one per text")
        List<@NotBlank String> fileSources) {
  @JsonIgnore
  @AssertTrue(message = "file_sources must have the same number of entries as texts")
  public boolean isSourceCountValid() {
    return fileSources == null || texts == null || fileSources.size() == texts.size();
  }
}

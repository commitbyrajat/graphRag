package com.graph.io.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(
    description =
        "Per-file upload outcomes in input order; accepted files continue indexing independently")
public record BatchIngestionResponse(
    int total, int accepted, int failed, List<FileResult> results) {
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record FileResult(
      String filename,
      @Schema(
              description =
                  "202 for accepted ingestion; otherwise the individual error HTTP status")
          int statusCode,
      IngestionResponse ingestion,
      ApiError error) {}
}

package com.graph.io.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Validation, connectivity, or LightRAG error")
public record ApiError(
    String code,
    String message,
    @Schema(description = "HTTP status returned by LightRAG, when available")
        Integer upstreamStatus,
    @Schema(description = "Original LightRAG JSON error, when available") JsonNode details) {}

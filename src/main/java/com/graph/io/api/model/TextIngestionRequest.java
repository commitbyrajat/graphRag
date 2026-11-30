package com.graph.io.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TextIngestionRequest(
    @NotBlank @Schema(example = "Atlas uses Neo4j for graph storage and Qdrant for vectors.")
        String text,
    @JsonProperty("file_source") @Schema(example = "atlas-overview.txt") String fileSource) {}

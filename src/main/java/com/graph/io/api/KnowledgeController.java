package com.graph.io.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.graph.io.api.model.KnowledgeQueryRequest;
import com.graph.io.service.KnowledgeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/knowledge", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Knowledge", description = "Retrieve evidence or ask LightRAG to generate an answer")
public class KnowledgeController {
  private final KnowledgeService service;

  public KnowledgeController(KnowledgeService service) {
    this.service = service;
  }

  @PostMapping(value = "/retrieve", consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Retrieve knowledge without generating an answer",
      description =
          "Calls LightRAG /query/data. "
              + "Preserves entities, relationships, chunks, references, status, and metadata. "
              + "Keyword extraction can still invoke the model. bypass mode is not supported here.")
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              schema = @Schema(type = "object"),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"status":"success","message":"Query processed successfully","data":{"entities":[],"relationships":[],"chunks":[],"references":[]},"metadata":{"mode":"mix"}}
                          """)))
  public JsonNode retrieve(@Valid @RequestBody KnowledgeQueryRequest request) {
    return service.retrieve(request);
  }

  @PostMapping(value = "/query", consumes = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Generate an answer using LightRAG knowledge",
      description =
          "Calls LightRAG /query. "
              + "Returns the original response and source references. Model selection belongs to LightRAG.")
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              schema = @Schema(type = "object"),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"response":"Atlas uses Neo4j and Qdrant.","references":[{"reference_id":"1","file_path":"atlas.txt"}]}
                          """)))
  public JsonNode query(@Valid @RequestBody KnowledgeQueryRequest request) {
    return service.query(request);
  }
}

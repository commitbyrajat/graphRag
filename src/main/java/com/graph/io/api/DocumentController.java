package com.graph.io.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.graph.io.api.model.BatchIngestionResponse;
import com.graph.io.api.model.IngestionResponse;
import com.graph.io.api.model.TextIngestionRequest;
import com.graph.io.api.model.TextsIngestionRequest;
import com.graph.io.service.DocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping(value = "/api/documents", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(
    name = "Documents",
    description = "Ingest documents and observe asynchronous LightRAG indexing")
public class DocumentController {
  private final DocumentService service;

  public DocumentController(DocumentService service) {
    this.service = service;
  }

  @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Upload multiple documents",
      description =
          "Send repeated multipart parts named files. "
              + "Each file is submitted separately to LightRAG, in input order. "
              + "Successful files keep their tracking IDs even if another file fails. "
              + "202 means every file was accepted; 207 means at least one failed, including when all fail.")
  @ApiResponse(responseCode = "202", description = "All files accepted for indexing")
  @ApiResponse(
      responseCode = "207",
      description = "Inspect each file's statusCode, ingestion, or error",
      content = @Content(schema = @Schema(implementation = BatchIngestionResponse.class)))
  public ResponseEntity<BatchIngestionResponse> upload(
      @RequestPart("files") List<MultipartFile> files) {
    BatchIngestionResponse response = service.ingestDocuments(files);
    return ResponseEntity.status(
            response.failed() == 0 ? HttpStatus.ACCEPTED : HttpStatus.MULTI_STATUS)
        .body(response);
  }

  @PostMapping(value = "/text", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(summary = "Ingest one text document")
  @ApiResponse(responseCode = "202", description = "Text accepted; poll the returned track_id")
  public IngestionResponse ingestText(@Valid @RequestBody TextIngestionRequest request) {
    return service.ingestText(request);
  }

  @PostMapping(value = "/texts", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(
      summary = "Ingest multiple text documents",
      description = "Optional file_sources must align with texts.")
  @ApiResponse(responseCode = "202", description = "Texts accepted; poll the returned track_id")
  public IngestionResponse ingestTexts(@Valid @RequestBody TextsIngestionRequest request) {
    return service.ingestTexts(request);
  }

  @GetMapping("/track-status/{trackId}")
  @Operation(
      summary = "Track indexing progress",
      description =
          "Returns LightRAG's original document status and metadata. "
              + "Wait until every document is processed; inspect error_msg for failed documents. "
              + "An unknown track ID may return an empty documents list.")
  @ApiResponse(
      responseCode = "200",
      content =
          @Content(
              schema = @Schema(type = "object"),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"track_id":"upload_example","documents":[{"id":"doc-123","status":"processed","file_path":"atlas.txt"}],"total_count":1,"status_summary":{"processed":1}}
                          """)))
  public JsonNode trackStatus(@PathVariable String trackId) {
    return service.trackStatus(trackId);
  }

  @GetMapping("/pipeline-status")
  @Operation(summary = "Inspect the LightRAG indexing pipeline")
  @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(type = "object")))
  public JsonNode pipelineStatus() {
    return service.pipelineStatus();
  }
}

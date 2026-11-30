package com.graph.io.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graph.io.api.model.ApiError;
import com.graph.io.api.model.BatchIngestionResponse;
import com.graph.io.api.model.BatchIngestionResponse.FileResult;
import com.graph.io.api.model.IngestionResponse;
import com.graph.io.api.model.TextIngestionRequest;
import com.graph.io.api.model.TextsIngestionRequest;
import com.graph.io.client.LightRagClient;
import com.graph.io.client.LightRagException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentService {
  private final LightRagClient client;
  private final ObjectMapper objectMapper;

  public DocumentService(LightRagClient client, ObjectMapper objectMapper) {
    this.client = client;
    this.objectMapper = objectMapper;
  }

  public BatchIngestionResponse ingestDocuments(List<MultipartFile> files) {
    if (files == null || files.isEmpty()) {
      throw new IllegalArgumentException("At least one file is required.");
    }
    // Validate the whole batch before any document is submitted.
    files.forEach(this::validateFile);
    List<FileResult> results = new ArrayList<>();
    int accepted = 0;
    for (MultipartFile file : files) {
      try {
        IngestionResponse ingestion = requireAccepted(client.upload(file));
        results.add(new FileResult(file.getOriginalFilename(), 202, ingestion, null));
        accepted++;
      } catch (LightRagException ex) {
        results.add(new FileResult(file.getOriginalFilename(), ex.statusCode(), null, ex.error()));
      }
    }
    return new BatchIngestionResponse(
        files.size(), accepted, files.size() - accepted, List.copyOf(results));
  }

  public IngestionResponse ingestText(TextIngestionRequest request) {
    return requireAccepted(client.ingestText(request));
  }

  public IngestionResponse ingestTexts(TextsIngestionRequest request) {
    return requireAccepted(client.ingestTexts(request));
  }

  public JsonNode trackStatus(String trackId) {
    return client.trackStatus(trackId);
  }

  public JsonNode pipelineStatus() {
    return client.pipelineStatus();
  }

  private void validateFile(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new IllegalArgumentException("Uploaded files must not be empty.");
    }
    String filename = file.getOriginalFilename();
    if (filename == null
        || filename.isBlank()
        || filename.equals(".")
        || filename.equals("..")
        || filename.contains("/")
        || filename.contains("\\")
        || filename.chars().anyMatch(Character::isISOControl)) {
      throw new IllegalArgumentException(
          "Each file must have a filename without directory paths or control characters.");
    }
  }

  private IngestionResponse requireAccepted(IngestionResponse response) {
    if (!response.accepted()) {
      throw new LightRagException(
          502,
          new ApiError(
              "UPSTREAM_INGESTION_REJECTED",
              "LightRAG did not acknowledge ingestion with a tracking ID.",
              null,
              objectMapper.valueToTree(response)));
    }
    return response;
  }
}

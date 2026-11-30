package com.graph.io.client;

import com.graph.io.api.model.ApiError;
import com.graph.io.api.model.IngestionResponse;
import com.graph.io.api.model.KnowledgeQueryRequest;
import com.graph.io.api.model.TextIngestionRequest;
import com.graph.io.api.model.TextsIngestionRequest;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.function.Supplier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class LightRagClient {
  private final RestClient restClient;
  private final ObjectMapper objectMapper;

  public LightRagClient(RestClient lightRagRestClient, ObjectMapper objectMapper) {
    this.restClient = lightRagRestClient;
    this.objectMapper = objectMapper;
  }

  public IngestionResponse upload(MultipartFile file) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
    headers.setContentDispositionFormData("file", file.getOriginalFilename());
    MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
    parts.add("file", new HttpEntity<>(file.getResource(), headers));
    return execute(() ->
        restClient
            .post()
            .uri("/documents/upload")
            .contentType(MediaType.MULTIPART_FORM_DATA)
            .body(parts)
            .retrieve()
            .body(IngestionResponse.class));
  }

  public IngestionResponse ingestText(TextIngestionRequest request) {
    return post("/documents/text", request, IngestionResponse.class);
  }

  public IngestionResponse ingestTexts(TextsIngestionRequest request) {
    return post("/documents/texts", request, IngestionResponse.class);
  }

  public JsonNode trackStatus(String trackId) {
    return execute(() ->
        restClient
            .get()
            .uri("/documents/track_status/{trackId}", trackId)
            .retrieve()
            .body(JsonNode.class));
  }

  public JsonNode pipelineStatus() {
    return execute(
        () -> restClient.get().uri("/documents/pipeline_status").retrieve().body(JsonNode.class));
  }

  public JsonNode retrieve(KnowledgeQueryRequest request) {
    return post("/query/data", request, JsonNode.class);
  }

  public JsonNode query(KnowledgeQueryRequest request) {
    return post("/query", request, JsonNode.class);
  }

  private <T> T post(String path, Object body, Class<T> responseType) {
    return execute(() ->
        restClient
            .post()
            .uri(path)
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
            .body(responseType));
  }

  private <T> T execute(Supplier<T> operation) {
    try {
      T body = operation.get();
      if (body == null) {
        throw new LightRagException(
            502,
            new ApiError(
                "UPSTREAM_INVALID_RESPONSE", "LightRAG returned an empty response.", null, null));
      }
      return body;
    } catch (RestClientResponseException ex) {
      int upstream = ex.getStatusCode().value();
      // An upstream authentication failure is a server configuration problem.
      int downstream =
          upstream >= 400 && upstream < 500 && upstream != 401 && upstream != 403 ? upstream : 502;
      JsonNode details = null;
      try {
        details = objectMapper.readTree(ex.getResponseBodyAsByteArray());
      } catch (JacksonException ignored) {
        // Do not expose a proxy's HTML page or raw transport diagnostics.
      }
      throw new LightRagException(
          downstream,
          new ApiError("UPSTREAM_HTTP_ERROR", "LightRAG rejected the request.", upstream, details));
    } catch (ResourceAccessException ex) {
      boolean timeout = isTimeout(ex);
      throw new LightRagException(
          timeout ? 504 : 503,
          new ApiError(
              timeout ? "UPSTREAM_TIMEOUT" : "UPSTREAM_UNAVAILABLE",
              timeout
                  ? "LightRAG did not respond before the configured timeout."
                  : "Unable to connect to LightRAG.",
              null,
              null));
    } catch (RestClientException ex) {
      throw new LightRagException(
          502,
          new ApiError(
              "UPSTREAM_INVALID_RESPONSE", "Unable to read the LightRAG response.", null, null));
    }
  }

  private boolean isTimeout(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
        return true;
      }
    }
    return false;
  }
}

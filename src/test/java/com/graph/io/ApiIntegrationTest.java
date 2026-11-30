package com.graph.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Exercises controller -> service -> real HTTP client against an isolated LightRAG stub. */
@SpringBootTest
@AutoConfigureMockMvc
class ApiIntegrationTest {
  private static final Queue<Reply> replies = new ConcurrentLinkedQueue<>();
  private static final List<ObservedRequest> observed = new CopyOnWriteArrayList<>();
  private static HttpServer upstream;
  private static ExecutorService executor;

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper objectMapper;

  @DynamicPropertySource
  static void configure(DynamicPropertyRegistry registry) throws IOException {
    upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    executor = Executors.newCachedThreadPool();
    upstream.setExecutor(executor);
    upstream.createContext("/", ApiIntegrationTest::handleUpstream);
    upstream.start();
    registry.add("lightrag.base-url", () -> "http://127.0.0.1:" + upstream.getAddress().getPort());
    registry.add("lightrag.api-key", () -> "test-key-only");
    registry.add("lightrag.connect-timeout", () -> "1s");
    registry.add("lightrag.read-timeout", () -> "2s");
  }

  @BeforeEach
  void resetStub() {
    replies.clear();
    observed.clear();
  }

  @AfterAll
  static void stopStub() {
    upstream.stop(0);
    executor.shutdownNow();
  }

  @Test
  void uploadsFilesIndividuallyAndKeepsSuccessfulTrackIdsAfterAConflict() throws Exception {
    replies.add(
        new Reply(
            200,
            """
            {"status":"success","message":"accepted","track_id":"upload-one"}
            """));
    replies.add(new Reply(409, "{\"detail\":\"Document already exists\"}"));

    mvc.perform(
            multipart("/api/documents/upload")
                .file(file("one.txt", "first document"))
                .file(file("two.txt", "second document")))
        .andExpect(status().isMultiStatus())
        .andExpect(jsonPath("$.total").value(2))
        .andExpect(jsonPath("$.accepted").value(1))
        .andExpect(jsonPath("$.failed").value(1))
        .andExpect(jsonPath("$.results[0].ingestion.track_id").value("upload-one"))
        .andExpect(jsonPath("$.results[1].statusCode").value(409))
        .andExpect(jsonPath("$.results[1].error.details.detail").value("Document already exists"));

    assertThat(observed).hasSize(2);
    assertThat(observed)
        .allSatisfy(request -> {
          assertThat(request.method()).isEqualTo("POST");
          assertThat(request.path()).isEqualTo("/documents/upload");
          assertThat(request.apiKey()).isEqualTo("test-key-only");
          assertThat(request.contentType()).startsWith("multipart/form-data;");
        });
    assertThat(observed.getFirst().body())
        .contains("name=\"file\"", "filename=\"one.txt\"", "first document");
    assertThat(observed.get(1).body()).contains("filename=\"two.txt\"", "second document");
  }

  @Test
  void returnsAcceptedWhenEveryFileWasQueued() throws Exception {
    replies.add(
        new Reply(
            200, "{\"status\":\"success\",\"message\":\"queued\",\"track_id\":\"upload-ok\"}"));
    mvc.perform(multipart("/api/documents/upload").file(file("ok.txt", "document")))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.accepted").value(1))
        .andExpect(jsonPath("$.failed").value(0));
  }

  @Test
  void validatesTheWholeBatchBeforeUploadingAnything() throws Exception {
    mvc.perform(
            multipart("/api/documents/upload")
                .file(file("valid.txt", "valid content"))
                .file(file("empty.txt", "")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    assertThat(observed).isEmpty();
  }

  @Test
  void forwardsTextAndAlignedTextBatchesUsingLightRagFieldNames() throws Exception {
    replies.add(
        new Reply(
            200, "{\"status\":\"success\",\"message\":\"queued\",\"track_id\":\"text-one\"}"));
    mvc.perform(
            post("/api/documents/text")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"Atlas uses Neo4j\",\"file_source\":\"atlas.txt\"}"))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.track_id").value("text-one"));
    assertThat(observed.getFirst().path()).isEqualTo("/documents/text");
    JsonNode textBody = objectMapper.readTree(observed.getFirst().body());
    assertThat(textBody.path("file_source").asText()).isEqualTo("atlas.txt");

    replies.add(
        new Reply(
            200, "{\"status\":\"success\",\"message\":\"queued\",\"track_id\":\"texts-two\"}"));
    mvc.perform(
            post("/api/documents/texts")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"texts\":[\"first\",\"second\"],\"file_sources\":[\"one.txt\",\"two.txt\"]}"))
        .andExpect(status().isAccepted());
    assertThat(observed.get(1).path()).isEqualTo("/documents/texts");
    assertThat(objectMapper.readTree(observed.get(1).body()).path("file_sources").size())
        .isEqualTo(2);
  }

  @Test
  void rejectsInvalidTextSourcesQueriesAndUnknownFieldsWithoutCallingLightRag() throws Exception {
    mvc.perform(
            post("/api/documents/text")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"   \"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/documents/texts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"texts\":[\"first\",\"second\"],\"file_sources\":[\"one.txt\"]}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/knowledge/retrieve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"Atlas\",\"mode\":\"unknown\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/knowledge/retrieve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"Atlas\",\"mode\":\"bypass\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/knowledge/query")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"Atlas\",\"stream\":true}"))
        .andExpect(status().isBadRequest());
    assertThat(observed).isEmpty();
  }

  @Test
  void forwardsIndexingAndPipelineStatusWithoutDroppingMetadata() throws Exception {
    replies.add(
        new Reply(
            200,
            """
            {"track_id":"upload-one","documents":[{"status":"failed","error_msg":"parse error","metadata":{"attempt":2}}],"total_count":1,"status_summary":{"failed":1}}
            """));
    mvc.perform(get("/api/documents/track-status/upload-one"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.documents[0].metadata.attempt").value(2))
        .andExpect(jsonPath("$.documents[0].error_msg").value("parse error"));
    assertThat(observed.getFirst().path()).isEqualTo("/documents/track_status/upload-one");

    replies.add(new Reply(200, "{\"busy\":true,\"latest_message\":\"Extracting entities\"}"));
    mvc.perform(get("/api/documents/pipeline-status"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.busy").value(true));
    assertThat(observed.get(1).path()).isEqualTo("/documents/pipeline_status");
  }

  @Test
  void preservesGraphEvidenceAndReferencesAndLetsLightRagChooseQueryDefaults() throws Exception {
    replies.add(
        new Reply(
            200,
            """
            {"status":"success","message":"ok","data":{"entities":[{"entity_name":"Atlas"}],"relationships":[{"src_id":"Atlas","tgt_id":"Neo4j"}],"chunks":[{"content":"Atlas uses Neo4j"}],"references":[{"reference_id":"1","file_path":"atlas.txt"}]},"metadata":{"mode":"mix"}}
            """));
    mvc.perform(
            post("/api/knowledge/retrieve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"Atlas architecture\",\"enable_rerank\":true,\"top_k\":20}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.entities[0].entity_name").value("Atlas"))
        .andExpect(jsonPath("$.data.relationships[0].tgt_id").value("Neo4j"))
        .andExpect(jsonPath("$.data.references[0].file_path").value("atlas.txt"));
    ObservedRequest request = observed.getFirst();
    assertThat(request.path()).isEqualTo("/query/data");
    assertThat(request.apiKey()).isEqualTo("test-key-only");
    JsonNode body = objectMapper.readTree(request.body());
    assertThat(body.path("mode").asText()).isEqualTo("mix");
    assertThat(body.path("top_k").asInt()).isEqualTo(20);
    assertThat(body.path("enable_rerank").asBoolean()).isTrue();
    assertThat(body.has("max_total_tokens")).isFalse();
    assertThat(body.has("model")).isFalse();
  }

  @Test
  void forwardsGeneratedAnswersAndIncludesReferences() throws Exception {
    replies.add(
        new Reply(
            200,
            "{\"response\":\"Atlas uses Neo4j.\",\"references\":[{\"reference_id\":\"1\",\"file_path\":\"atlas.txt\"}]}"));
    mvc.perform(
            post("/api/knowledge/query")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"What does Atlas use?\",\"include_references\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.response").value("Atlas uses Neo4j."))
        .andExpect(jsonPath("$.references[0].file_path").value("atlas.txt"));
    assertThat(observed.getFirst().path()).isEqualTo("/query");
  }

  @Test
  void reportsUpstreamAuthAndValidationFailuresWithoutExposingConfiguredSecrets() throws Exception {
    replies.add(new Reply(401, "{\"detail\":\"Invalid API key\"}"));
    mvc.perform(
            post("/api/knowledge/query")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"Atlas architecture\"}"))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.upstreamStatus").value(401))
        .andExpect(jsonPath("$.code").value("UPSTREAM_HTTP_ERROR"));
    replies.add(new Reply(422, "{\"detail\":[{\"msg\":\"query too short\"}]}"));
    mvc.perform(
            post("/api/knowledge/query")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"x\"}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.details.detail[0].msg").value("query too short"));
  }

  @Test
  void mapsSlowLightRagResponsesToGatewayTimeout() throws Exception {
    replies.add(new Reply(200, "{\"response\":\"late\"}", 3000));
    mvc.perform(
            post("/api/knowledge/query")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"Atlas architecture\"}"))
        .andExpect(status().isGatewayTimeout())
        .andExpect(jsonPath("$.code").value("UPSTREAM_TIMEOUT"));
  }

  @Test
  void rejectsEmptyOrMalformedUpstreamResponses() throws Exception {
    replies.add(new Reply(200, ""));
    mvc.perform(get("/api/documents/pipeline-status")).andExpect(status().isBadGateway());
    replies.add(new Reply(200, "not-json"));
    mvc.perform(get("/api/documents/pipeline-status")).andExpect(status().isBadGateway());
  }

  @Test
  void servesSwaggerUiAndDocumentsEveryEndpointIncludingBatchUploads() throws Exception {
    String body =
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.info.title").value("GraphRAG LightRAG API"))
            .andExpect(jsonPath("$.paths['/api/documents/upload'].post.responses['202']").exists())
            .andExpect(jsonPath("$.paths['/api/documents/upload'].post.responses['207']").exists())
            .andExpect(jsonPath("$.paths['/api/documents/text'].post").exists())
            .andExpect(jsonPath("$.paths['/api/documents/texts'].post").exists())
            .andExpect(jsonPath("$.paths['/api/documents/track-status/{trackId}'].get").exists())
            .andExpect(jsonPath("$.paths['/api/documents/pipeline-status'].get").exists())
            .andExpect(jsonPath("$.paths['/api/knowledge/retrieve'].post").exists())
            .andExpect(jsonPath("$.paths['/api/knowledge/query'].post").exists())
            .andExpect(jsonPath("$.paths['/api/knowledge/query'].post.responses['422']").exists())
            .andExpect(jsonPath("$.paths['/api/knowledge/query'].post.responses['429']").exists())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode multipartSchema =
        objectMapper
            .readTree(body)
            .path("paths")
            .path("/api/documents/upload")
            .path("post")
            .path("requestBody")
            .path("content")
            .path("multipart/form-data")
            .path("schema");
    assertThat(multipartSchema.path("properties").path("files").path("type").asText())
        .isEqualTo("array");
    assertThat(
            multipartSchema.path("properties").path("files").path("items").path("format").asText())
        .isEqualTo("binary");
    assertThat(body).doesNotContain("test-key-only");
    mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    assertThat(observed).isEmpty();
  }

  private static MockMultipartFile file(String filename, String content) {
    return new MockMultipartFile(
        "files", filename, "text/plain", content.getBytes(StandardCharsets.UTF_8));
  }

  private static void handleUpstream(HttpExchange exchange) throws IOException {
    try (exchange) {
      observed.add(
          new ObservedRequest(
              exchange.getRequestMethod(),
              exchange.getRequestURI().getPath(),
              exchange.getRequestHeaders().getFirst("X-API-Key"),
              exchange.getRequestHeaders().getFirst("Content-Type"),
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
      Reply reply = replies.poll();
      if (reply == null) {
        reply = new Reply(500, "{\"detail\":\"Unexpected test request\"}");
      }
      if (reply.delayMillis() > 0) {
        try {
          Thread.sleep(reply.delayMillis());
        } catch (InterruptedException exception) {
          Thread.currentThread().interrupt();
          return;
        }
      }
      byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
      exchange.getResponseBody().write(body);
    } catch (IOException exception) {
      // A timeout intentionally closes the client connection before the stub writes.
      if (!(exception.getMessage() != null
          && (exception.getMessage().contains("Broken pipe")
              || exception.getMessage().contains("closed")))) {
        throw exception;
      }
    }
  }

  private record Reply(int status, String body, long delayMillis) {
    Reply(int status, String body) {
      this(status, body, 0);
    }
  }

  private record ObservedRequest(
      String method, String path, String apiKey, String contentType, String body) {}
}

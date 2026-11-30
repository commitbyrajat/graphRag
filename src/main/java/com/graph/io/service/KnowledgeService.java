package com.graph.io.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.graph.io.api.model.KnowledgeQueryRequest;
import com.graph.io.client.LightRagClient;
import org.springframework.stereotype.Service;

@Service
public class KnowledgeService {
  private final LightRagClient client;

  public KnowledgeService(LightRagClient client) {
    this.client = client;
  }

  public JsonNode retrieve(KnowledgeQueryRequest request) {
    if ("bypass".equals(request.mode())) {
      throw new IllegalArgumentException(
          "bypass mode does not retrieve knowledge; use the query endpoint instead.");
    }
    return client.retrieve(request);
  }

  public JsonNode query(KnowledgeQueryRequest request) {
    return client.query(request);
  }
}

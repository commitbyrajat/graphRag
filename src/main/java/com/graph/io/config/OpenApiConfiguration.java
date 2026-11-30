package com.graph.io.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {
  @Bean
  public OpenAPI lightRagOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("GraphRAG LightRAG API")
                .version("1.0")
                .description(
                    "Document ingestion, indexing progress, and knowledge retrieval through LightRAG. "
                        + "The server supplies its configured LightRAG credential. "
                        + "Ingestion acknowledgements do not mean indexing is complete."));
  }
}

package com.graph.io.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "lightrag")
public record LightRagProperties(
    @NotNull URI baseUrl,
    @NotBlank String apiKey,
    @NotNull Duration connectTimeout,
    @NotNull Duration readTimeout) {

  @AssertTrue(message = "base-url must be an HTTP(S) URL without credentials, query, or fragment")
  public boolean isBaseUrlValid() {
    return baseUrl != null
        && baseUrl.getHost() != null
        && ("http".equalsIgnoreCase(baseUrl.getScheme())
            || "https".equalsIgnoreCase(baseUrl.getScheme()))
        && baseUrl.getUserInfo() == null
        && baseUrl.getQuery() == null
        && baseUrl.getFragment() == null;
  }

  @AssertTrue(message = "connect-timeout and read-timeout must be positive")
  public boolean isTimeoutsValid() {
    return connectTimeout != null
        && connectTimeout.isPositive()
        && readTimeout != null
        && readTimeout.isPositive();
  }

  @Override
  public String toString() {
    return "LightRagProperties[baseUrl="
        + baseUrl
        + ", apiKey=<redacted>, connectTimeout="
        + connectTimeout
        + ", readTimeout="
        + readTimeout
        + "]";
  }
}

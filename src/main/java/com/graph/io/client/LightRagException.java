package com.graph.io.client;

import com.graph.io.api.model.ApiError;

public class LightRagException extends RuntimeException {
  private final int statusCode;
  private final ApiError error;

  public LightRagException(int statusCode, ApiError error) {
    super(error.message());
    this.statusCode = statusCode;
    this.error = error;
  }

  public int statusCode() {
    return statusCode;
  }

  public ApiError error() {
    return error;
  }
}

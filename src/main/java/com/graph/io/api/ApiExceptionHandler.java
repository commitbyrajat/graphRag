package com.graph.io.api;

import com.graph.io.api.model.ApiError;
import com.graph.io.client.LightRagException;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {
  @ExceptionHandler(LightRagException.class)
  @ApiResponse(
      responseCode = "409",
      description = "LightRAG source-name conflict",
      content = @Content(schema = @Schema(implementation = ApiError.class)))
  @ApiResponse(
      responseCode = "413",
      description = "LightRAG upload limit exceeded",
      content = @Content(schema = @Schema(implementation = ApiError.class)))
  @ApiResponse(
      responseCode = "422",
      description = "LightRAG request validation failed",
      content = @Content(schema = @Schema(implementation = ApiError.class)))
  @ApiResponse(
      responseCode = "429",
      description = "LightRAG rate or admission limit exceeded",
      content = @Content(schema = @Schema(implementation = ApiError.class)))
  @ApiResponse(
      responseCode = "502",
      description = "LightRAG error, invalid response, or rejected server credentials",
      content = @Content(schema = @Schema(implementation = ApiError.class)))
  @ApiResponse(
      responseCode = "503",
      description = "Cannot connect to LightRAG",
      content = @Content(schema = @Schema(implementation = ApiError.class)))
  @ApiResponse(
      responseCode = "504",
      description = "LightRAG request timed out",
      content = @Content(schema = @Schema(implementation = ApiError.class)))
  public ResponseEntity<ApiError> handleLightRag(LightRagException exception) {
    return ResponseEntity.status(exception.statusCode()).body(exception.error());
  }

  @ExceptionHandler(IllegalArgumentException.class)
  @ApiResponse(
      responseCode = "400",
      description = "Invalid input",
      content = @Content(schema = @Schema(implementation = ApiError.class)))
  public ResponseEntity<ApiError> handleInvalidInput(IllegalArgumentException exception) {
    return ResponseEntity.badRequest()
        .body(new ApiError("INVALID_REQUEST", exception.getMessage(), null, null));
  }

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception exception,
      Object body,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    String message = "The request is invalid.";
    if (exception instanceof MethodArgumentNotValidException validation) {
      message =
          validation.getBindingResult().getAllErrors().stream()
              .map(error -> error.getDefaultMessage())
              .distinct()
              .reduce((first, second) -> first + "; " + second)
              .orElse(message);
    } else if (exception instanceof MaxUploadSizeExceededException) {
      message = "Uploaded files exceed the configured multipart size limit.";
    } else if (exception instanceof ErrorResponse errorResponse) {
      message = errorResponse.getBody().getDetail();
    }
    return super.handleExceptionInternal(
        exception,
        new ApiError(
            status.value() == 413 ? "PAYLOAD_TOO_LARGE" : "INVALID_REQUEST", message, null, null),
        headers,
        status,
        request);
  }
}

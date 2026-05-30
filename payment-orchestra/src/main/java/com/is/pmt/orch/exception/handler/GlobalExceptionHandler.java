package com.is.pmt.orch.exception.handler;

import com.is.pmt.orch.exception.ResourceNotFoundException;
import com.is.pmt.orch.model.dto.ErrorResponseDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;

import java.time.LocalDateTime;
import java.util.stream.Collectors;

/**
 * Centralized exception handler for mapping exceptions to clean HTTP responses in Spring MVC.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * Intercepts and handles {@link ResourceNotFoundException} when a UUID lookup fails in the repository.
     * Maps the error to an HTTP `404 Not Found` response with a structured transaction not found error code.
     *
     * @param ex the thrown exception containing details and error code
     * @return the {@link ResponseEntity} wrapping the mapped {@link ErrorResponseDto} details
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponseDto> handleTransactionNotFound(ResourceNotFoundException ex) {
        log.error(ex.getMessage());
        ErrorResponseDto error = ErrorResponseDto.builder()
                .errorCode(ex.getErrorCode())
                .message(ex.getMessage())
                .timestamp(LocalDateTime.now())
                .build();
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
    }

    /**
     * Handles standard JSR-380 request body parameter validation constraints failures
     * (e.g. invalid request formats inside validated JSON payloads).
     *
     * @param ex the binding validation validation exception
     * @return the {@link ResponseEntity} wrapping the mapped {@link ErrorResponseDto} details
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponseDto> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        String details = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining(", "));
        log.warn("Validation error: {}", details);
        ErrorResponseDto error = ErrorResponseDto.builder()
                .errorCode("INVALID_INPUT")
                .message("Validation failed: " + details)
                .timestamp(LocalDateTime.now())
                .build();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    /**
     * Handles method parameter validation constraints failures (e.g. blank headers or query strings)
     * compliant with Spring Boot 4.0 / Spring 7.0.7 implementations.
     *
     * @param ex the method parameter validation exception
     * @return the {@link ResponseEntity} wrapping the mapped {@link ErrorResponseDto} details
     */
    @ExceptionHandler(org.springframework.web.method.annotation.HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponseDto> handleHandlerMethodValidation(
            org.springframework.web.method.annotation.HandlerMethodValidationException ex) {
        String details = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream())
                .map(err -> err.getDefaultMessage())
                .collect(Collectors.joining(", "));
        log.warn("Method parameter validation failed: {}", details);
        ErrorResponseDto error = ErrorResponseDto.builder()
                .errorCode("INVALID_INPUT")
                .message("Validation failed: " + details)
                .timestamp(LocalDateTime.now())
                .build();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    /**
     * Handles malformed request JSON, unparseable bodies, or missing required controller headers.
     *
     * @param ex the unreadable or missing input exception
     * @return the {@link ResponseEntity} wrapping the mapped {@link ErrorResponseDto} details
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, MissingRequestHeaderException.class})
    public ResponseEntity<ErrorResponseDto> handleBadRequestExceptions(Exception ex) {
        log.warn("Bad request exception: {}", ex.getMessage());
        ErrorResponseDto error = ErrorResponseDto.builder()
                .errorCode("INVALID_INPUT")
                .message(ex.getMessage())
                .timestamp(LocalDateTime.now())
                .build();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    /**
     * Handles database unique constraint violations (e.g., duplicated unique merchantTransactionId keys).
     * Maps the database conflict to an HTTP `409 Conflict` response.
     *
     * @param ex the database unique constraint violation exception
     * @return the {@link ResponseEntity} wrapping the mapped {@link ErrorResponseDto} details
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponseDto> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        log.error("Database unique constraint violation: {}", ex.getMessage());
        ErrorResponseDto error = ErrorResponseDto.builder()
                .errorCode("DUPLICATE_TRANSACTION")
                .message("Duplicate transaction or key violation error")
                .timestamp(LocalDateTime.now())
                .build();
        return ResponseEntity.status(HttpStatus.CONFLICT).body(error);
    }

    /**
     * Fallback generic interceptor for any unhandled system runtime exceptions.
     * Maps the unhandled error safely to an HTTP `500 Internal Server Error` response.
     *
     * @param ex the generic unhandled system exception
     * @return the {@link ResponseEntity} wrapping the mapped {@link ErrorResponseDto} details
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponseDto> handleGenericException(Exception ex) {
        log.error("Unhandled exception: ", ex);
        ErrorResponseDto error = ErrorResponseDto.builder()
                .errorCode("INTERNAL_SERVER_ERROR")
                .message("An unexpected error occurred")
                .timestamp(LocalDateTime.now())
                .build();
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
    }
}


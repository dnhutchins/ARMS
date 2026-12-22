package edu.virginia.arms.exception;

import edu.virginia.arms.dto.response.ErrorResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

/**
 * Global exception handler for all REST controllers.
 * Converts exceptions to standardized error responses.
 */
@Slf4j
@RestControllerAdvice(basePackages = "edu.virginia.arms.controller.api")
public class GlobalExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(ResourceNotFoundException ex) {
        log.warn("Not found: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.notFound(ex.getMessage()));
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ErrorResponse> handleConflict(ConflictException ex) {
        log.warn("Conflict: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.conflict(ex.getMessage()));
    }

    @ExceptionHandler(DecisionNotificationException.class)
    public ResponseEntity<ErrorResponse> handleDecisionNotification(DecisionNotificationException ex) {
        // The decision was NOT recorded because the source system rejected it or was
        // unreachable (notify-first architecture). 409 conflicts map to 409; anything
        // else (undeclared value, transport error, other non-2xx) maps to 502 Bad
        // Gateway since the failure originates upstream. The caller should retry.
        HttpStatus status = ex.getSourceStatus() == 409 ? HttpStatus.CONFLICT : HttpStatus.BAD_GATEWAY;
        log.warn("Decision not recorded (source status {}): {}", ex.getSourceStatus(), ex.getMessage());
        return ResponseEntity.status(status)
                .body(ErrorResponse.builder()
                        .status(status.value())
                        .error(status == HttpStatus.CONFLICT ? "Conflict" : "SourceSystemUnavailable")
                        .detail(ex.getMessage())
                        .timestamp(System.currentTimeMillis())
                        .build());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        log.warn("Validation failed: {}", detail);
        return ResponseEntity.badRequest()
                .body(ErrorResponse.badRequest(detail));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneric(Exception ex) {
        log.error("Unexpected error", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.builder()
                        .status(500)
                        .error("InternalServerError")
                        .detail("An unexpected error occurred")
                        .timestamp(System.currentTimeMillis())
                        .build());
    }
}

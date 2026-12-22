package edu.virginia.arms.exception;

import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.security.access.AccessDeniedException;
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
        HttpStatus status = switch (ex.getSourceStatus()) {
            case 409 -> HttpStatus.CONFLICT;
            case 400 -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> HttpStatus.BAD_GATEWAY;
        };
        log.warn("Decision not recorded (source status {}): {}", ex.getSourceStatus(), ex.getMessage());
        return ResponseEntity.status(status)
                .body(ErrorResponse.builder()
                        .status(status.value())
                        .error(status == HttpStatus.BAD_GATEWAY ? "SourceSystemUnavailable" : "RefusedBySourceSystem")
                        .detail(ex.getMessage())
                        .timestamp(System.currentTimeMillis())
                        .build());
    }

    @ExceptionHandler(SarmProtocolException.class)
    public ResponseEntity<ErrorResponse> handleSarmProtocol(SarmProtocolException ex) {
        return error(HttpStatus.BAD_GATEWAY, "SourceSystemUnavailable", ex);
    }

    @ExceptionHandler(ConnectorTestException.class)
    public ResponseEntity<ErrorResponse> handleConnectorTest(ConnectorTestException ex) {
        return error(HttpStatus.BAD_GATEWAY, "ConnectorUnreachable", ex);
    }

    // Without this, a failed @PreAuthorize check would fall through to the 500 handler.
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
        return error(HttpStatus.FORBIDDEN, "Forbidden", ex);
    }

    @ExceptionHandler({IllegalArgumentException.class, ServletRequestBindingException.class,
            HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception ex) {
        return error(HttpStatus.BAD_REQUEST, "BadRequest", ex);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleIllegalState(IllegalStateException ex) {
        return error(HttpStatus.CONFLICT, "Conflict", ex);
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String error, Exception ex) {
        log.warn("{}: {}", error, ex.getMessage());
        return ResponseEntity.status(status)
                .body(ErrorResponse.builder()
                        .status(status.value())
                        .error(error)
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

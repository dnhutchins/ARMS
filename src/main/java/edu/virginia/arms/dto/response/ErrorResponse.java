package edu.virginia.arms.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Standard error response for all API endpoints.
 * Follows SARM spec §10 conventions.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ErrorResponse {
    private int status;
    private String error;
    private String detail;
    private String scimType;
    private long timestamp;

    public static ErrorResponse badRequest(String detail) {
        return ErrorResponse.builder()
                .status(400)
                .error("BadRequest")
                .detail(detail)
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static ErrorResponse notFound(String detail) {
        return ErrorResponse.builder()
                .status(404)
                .error("NotFound")
                .detail(detail)
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static ErrorResponse unauthorized(String detail) {
        return ErrorResponse.builder()
                .status(401)
                .error("Unauthorized")
                .detail(detail)
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static ErrorResponse forbidden(String detail) {
        return ErrorResponse.builder()
                .status(403)
                .error("Forbidden")
                .detail(detail)
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static ErrorResponse conflict(String detail) {
        return ErrorResponse.builder()
                .status(409)
                .error("Conflict")
                .detail(detail)
                .timestamp(System.currentTimeMillis())
                .build();
    }
}

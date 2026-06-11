package edu.virginia.arms.dto.request;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.Data;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Request body for creating or updating a Connector.
 * The optional 'id' field is used only on the edit form to carry the
 * entity's UUID through the hidden <input> — it is ignored during create.
 */
@Data
public class ConnectorCreateRequest {

    private UUID id;

    @NotBlank(message = "Connector name is required")
    private String name;

    @NotBlank(message = "Connector type is required")
    private String type;

    @NotBlank(message = "Base URL is required")
    private String baseUrl;

    private String authMethod = "bearer";

    /**
     * Credentials for the source system. Accepts either a JSON object
     * (REST API, deserialized by Jackson into a Map) or a JSON string
     * (web form textarea). The service layer normalizes both to Map&lt;String, Object&gt;.
     */
    @ValidJson(message = "Credentials must be valid JSON")
    private Object credentials;

    /**
     * Connector-specific configuration. Accepts either a JSON object
     * (REST API) or a JSON string (web form). The service layer normalizes both.
     */
    @ValidJson(message = "Config must be valid JSON")
    private Object config;

    private String description;

    private String status = "ACTIVE";

    /**
     * Validates that a non-blank string is valid JSON (a JSON object or array).
     * Blank/empty values are allowed — use @NotBlank if the field must be provided.
     */
    @Documented
    @Constraint(validatedBy = ValidJson.JsonValidator.class)
    @Target({ElementType.FIELD, ElementType.METHOD, ElementType.ANNOTATION_TYPE, ElementType.PARAMETER})
    @Retention(RetentionPolicy.RUNTIME)
    public @interface ValidJson {
        String message() default "Must be valid JSON";
        Class<?>[] groups() default {};
        Class<? extends Payload>[] payload() default {};

        class JsonValidator implements ConstraintValidator<ValidJson, Object> {
            private static final TypeReference<Map<String, Object>> MAP_TYPE =
                    new TypeReference<Map<String, Object>>() {};
            private static final TypeReference<List<Object>> LIST_TYPE =
                    new TypeReference<List<Object>>() {};

            @Override
            public boolean isValid(Object value, ConstraintValidatorContext context) {
                if (value == null || (value instanceof String s && s.isBlank())) {
                    return true; // blank is allowed — use @NotBlank if required
                }
                String json;
                if (value instanceof String s) {
                    json = s;
                } else {
                    // Already deserialized (e.g. REST API call with Map) — always valid
                    return true;
                }
                try {
                    ObjectMapper mapper = new ObjectMapper();
                    mapper.readTree(json);
                    return true;
                } catch (JsonProcessingException e) {
                    return false;
                }
            }
        }
    }
}

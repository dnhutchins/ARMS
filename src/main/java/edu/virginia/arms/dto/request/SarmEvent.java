package edu.virginia.arms.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SARM v0.3 §7 Event Envelope (inbound webhook from a Source System).
 *
 * <p>SARM standardizes only this envelope; it defines NO event vocabulary
 * (§7.2). The {@code type} field is an opaque, Source-System-determined string
 * declared through the capability exchange (§4.7). A consumer MUST ignore
 * event types it does not recognize.</p>
 *
 * <p>Events are unidirectional (SS → AE), delivered at-least-once; the event
 * {@code id} is the consumer's idempotency key (§7.3).</p>
 *
 * <pre>
 * {
 *   "schemas": ["urn:ietf:params:sarm:api:messages:1.0:Event"],
 *   "id": "evt-...",
 *   "type": "remediation.confirmed",
 *   "occurredAt": "2026-05-15T09:14:01Z",
 *   "source": "https://source.example.edu",
 *   "data": { ... }
 * }
 * </pre>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class SarmEvent {

    public static final String SCHEMA = "urn:ietf:params:sarm:api:messages:1.0:Event";

    /** Conventional (illustrative only) event type names — NOT defined by SARM. */
    public static final String TYPE_REMEDIATION_CONFIRMED = "remediation.confirmed";
    public static final String TYPE_SCOPE_DISCOVERED = "scope.discovered";

    private List<String> schemas;

    /** Unique event identifier; the consumer's idempotency key (§7.3). */
    private String id;

    /** Source-System-determined event type string (§7.2). */
    private String type;

    /** RFC3339 timestamp of when the event occurred. */
    private String occurredAt;

    /** Identifies the emitting Source System. */
    private String source;

    /** Event-specific payload. */
    @Builder.Default
    private Map<String, Object> data = new HashMap<>();
}

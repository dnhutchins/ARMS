package edu.virginia.arms.controller.api;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.dao.DataIntegrityViolationException;
import edu.virginia.arms.security.SarmPeer;
import edu.virginia.arms.dto.request.SarmEvent;
import edu.virginia.arms.service.SarmEventService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SARM v0.3 §7 Event / Webhook receiver.
 *
 * <p>Inbound, unidirectional (SS → AE) endpoint that consumes the SARM event
 * envelope. This is the "return channel" the AE declares during the capability
 * exchange (§4.7) and the return path for asynchronous Decision processing
 * (§5.4). Delivery is at-least-once; the event {@code id} is the idempotency
 * key (§7.3).</p>
 *
 * <p>SARM defines no event vocabulary (§7.2): unrecognized types are accepted
 * and ignored. Errors use the SCIM-style Error object (§10).</p>
 *
 * <p>Authenticated (§8) by the event token ARMS issued to this Source System in its
 * returnChannel, which also establishes which source an event came from.</p>
 */
@Slf4j
@RestController
@RequestMapping("/sarm/v1")
@RequiredArgsConstructor
@Tag(name = "SARM Event API", description = "SARM v0.3 §7 Event / Webhook receiver")
public class SarmEventController {

    private static final String EVENT_SCHEMA = "urn:ietf:params:sarm:api:messages:1.0:Event";
    private static final String ERROR_SCHEMA = "urn:ietf:params:sarm:api:messages:1.0:Error";

    private final SarmEventService eventService;

    @Operation(summary = "SARM v0.3 §7 — receive a Source System event (webhook)")
    @PostMapping(value = "/events", consumes = {MediaType.APPLICATION_JSON_VALUE, "application/scim+json"}, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> receive(@RequestBody(required = false) SarmEvent event,
                                     @AuthenticationPrincipal SarmPeer peer) {
        if (event == null) {
            return scimError(HttpStatus.BAD_REQUEST, "invalidValue", "Request body must be a SARM event envelope");
        }
        // The envelope MUST carry an id (the idempotency key, §7.3). Reject if absent.
        if (event.getId() == null || event.getId().isBlank()) {
            return scimError(HttpStatus.BAD_REQUEST, "invalidValue", "Event envelope requires an 'id'");
        }

        SarmEventService.Result result;
        try {
            result = eventService.receive(event, peer);
        } catch (DataIntegrityViolationException e) {
            // Lost a race with a concurrent delivery of the same event id (§7.3).
            result = SarmEventService.Result.DUPLICATE;
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("schemas", List.of(EVENT_SCHEMA));
        body.put("id", event.getId());
        body.put("status", result == SarmEventService.Result.DUPLICATE ? "duplicate" : "accepted");

        // 200 for both accepted and idempotent duplicate — the sender need not retry.
        return ResponseEntity.ok(body);
    }

    private ResponseEntity<Map<String, Object>> scimError(HttpStatus status, String scimType, String detail) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("schemas", List.of(ERROR_SCHEMA));
        body.put("status", String.valueOf(status.value()));
        body.put("scimType", scimType);
        body.put("detail", detail);
        return ResponseEntity.status(status).body(body);
    }
}

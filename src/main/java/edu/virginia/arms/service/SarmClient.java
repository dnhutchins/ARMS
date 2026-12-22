package edu.virginia.arms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.virginia.arms.dto.response.SarmCapabilitiesRequest;
import edu.virginia.arms.dto.response.SarmCapabilitiesResponse;
import edu.virginia.arms.dto.response.SarmDecision;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.dto.response.SarmScopeItemListResponse;
import edu.virginia.arms.exception.SarmProtocolException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HTTP client for the Source System side of SARM: capability exchange (§4.7), scope
 * discovery (§4) and decision notification (§5).
 *
 * <p>Follows the body-authoritative rule (§10) throughout: the HTTP status is a hint, and a
 * response without a recognizable SARM body is a transport condition, never an answer.</p>
 */
@Slf4j
@Service
public class SarmClient {

    static final String SCHEMA_CAPABILITIES = "urn:ietf:params:sarm:api:messages:1.0:Capabilities";
    static final String SCHEMA_LIST_RESPONSE = "urn:ietf:params:sarm:api:messages:1.0:ListResponse";
    static final String SCHEMA_ERROR = "urn:ietf:params:sarm:api:messages:1.0:Error";

    private static final MediaType SCIM_JSON = MediaType.parseMediaType("application/scim+json");
    private static final int PAGE_SIZE = 1000;

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    public SarmClient(RestTemplateBuilder builder, ObjectMapper objectMapper) {
        // Decisions are sent inside a database transaction, so a hung source must not be
        // able to hold a connection indefinitely.
        this.restTemplate = builder
                .setConnectTimeout(Duration.ofSeconds(5))
                .setReadTimeout(Duration.ofSeconds(15))
                .build();
        this.objectMapper = objectMapper;
    }

    // ==================== Capability Exchange (§4.7) ====================

    /**
     * Exchange capabilities with a Source System.
     *
     * @param returnChannel where the source may deliver events, or null for synchronous only
     */
    public SarmCapabilitiesResponse capabilitiesHandshake(String baseUrl, String bearerToken,
                                                          Map<String, Object> returnChannel) {
        WireResponse response = call(HttpMethod.POST, uri(baseUrl, "/sarm/v1/capabilities"),
                SarmCapabilitiesRequest.attestationEngine(returnChannel), bearerToken);
        requireSuccess(response, SCHEMA_CAPABILITIES, "capability exchange");

        SarmCapabilitiesResponse capabilities = convert(response.body(), SarmCapabilitiesResponse.class);
        if (capabilities.getSigning() != null
                && Boolean.TRUE.equals(capabilities.getSigning().getRequiresPeerSignatures())) {
            // It MUST reject every unsigned Decision (§11.6), so fail now, not at the first decision.
            throw new SarmProtocolException("The source system requires signed Decisions (§11.6), "
                    + "which ARMS does not support yet.");
        }
        log.info("SARM capability exchange with {}: conformanceLevel={}, supportsAsync={}, events={}",
                baseUrl, capabilities.getConformanceLevel(), capabilities.getSupportsAsync(),
                capabilities.getEvents());
        return capabilities;
    }

    // ==================== Scope Discovery (§4) ====================

    /**
     * Fetch the complete scope. The result drives removal of items the source no longer
     * lists, so a partial or unrecognizable answer throws instead of returning a short list.
     */
    public List<SarmScopeItem> fetchScopeItems(String baseUrl, String bearerToken) {
        Map<String, SarmScopeItem> items = new LinkedHashMap<>();
        int received = 0;

        while (true) {
            SarmScopeItemListResponse page = fetchScopeItemPage(baseUrl, received + 1, PAGE_SIZE, bearerToken);
            List<SarmScopeItem> resources = page.getResources() != null ? page.getResources() : List.of();
            received += resources.size();
            for (SarmScopeItem item : resources) {
                if (isWellFormed(item)) {
                    items.put(item.getId(), item);
                }
            }

            // A source may cap pages below the requested count, so advance by what arrived
            // and stop on totalResults, not on a short page.
            if (received >= page.getTotalResults()) {
                break;
            }
            if (resources.isEmpty()) {
                throw new SarmProtocolException("Source system reported " + page.getTotalResults()
                        + " scope items but returned only " + received + "; refusing a partial scope.");
            }
        }
        log.info("SARM scope discovery from {}: {} received, {} usable", baseUrl, received, items.size());
        return List.copyOf(items.values());
    }

    public SarmScopeItemListResponse fetchScopeItemPage(String baseUrl, int startIndex, int count,
                                                        String bearerToken) {
        URI uri = UriComponentsBuilder.fromUri(uri(baseUrl, "/sarm/v1/ScopeItems"))
                .queryParam("startIndex", startIndex)
                .queryParam("count", count)
                .build().toUri();
        WireResponse response = call(HttpMethod.GET, uri, null, bearerToken);
        requireSuccess(response, SCHEMA_LIST_RESPONSE, "scope discovery");

        SarmScopeItemListResponse page = convert(response.body(), SarmScopeItemListResponse.class);
        if (page.getTotalResults() == null) {
            throw new SarmProtocolException("Scope discovery response has no totalResults (§4.3).");
        }
        return page;
    }

    /** An item missing required fields, above all decisionOptions, is not presented (§3.3.1). */
    private boolean isWellFormed(SarmScopeItem item) {
        boolean ok = hasText(item.getId()) && hasText(item.getSubjectId())
                && hasText(item.getSubjectLabel()) && hasText(item.getCertifierHint())
                && item.getDecisionOptions() != null && !item.getDecisionOptions().isEmpty()
                && item.getDecisionOptions().stream().allMatch(o -> hasText(o.getValue()));
        if (!ok) {
            log.warn("Skipping malformed ScopeItem id={}: a required field is missing (§3.3)", item.getId());
        }
        return ok;
    }

    // ==================== Decision Notification (§5) ====================

    /**
     * A Source System's answer to a Decision, interpreted per §5.4.
     *
     * @param status        HTTP status; a hint only (§10)
     * @param authoritative whether a recognizable SARM body came with it
     * @param held          the Decision the source now holds, on a 2xx
     * @param detail        the source's error text, if any
     */
    public record DecisionAck(int status, boolean authoritative, SarmDecision held, String detail) {
        /** 201 or 200: the source has recorded the decision. */
        public boolean completed() { return authoritative && (status == 201 || status == 200); }
        /** 202: accepted; completion arrives later as an event. */
        public boolean async() { return authoritative && status == 202; }
        /** 400 or 409 from SARM itself: retrying the same request cannot succeed. */
        public boolean refused() { return authoritative && (status == 400 || status == 409); }
    }

    /**
     * Notify a Source System of one Decision. A retry MUST reuse the Decision id (§5.4).
     *
     * @throws SarmProtocolException if the source could not be reached
     */
    public DecisionAck sendDecision(String baseUrl, SarmDecision decision, String bearerToken) {
        WireResponse response = call(HttpMethod.POST, uri(baseUrl, "/sarm/v1/Decisions"), decision, bearerToken);
        log.info("SARM decision {} for scopeItem {} -> HTTP {}",
                decision.getId(), decision.getScopeItemId(), response.status());

        if (response.isSuccess()) {
            boolean recognized = hasSchema(response.body(), SarmDecision.SCHEMA);
            return new DecisionAck(response.status(), recognized,
                    recognized ? convert(response.body(), SarmDecision.class) : null, null);
        }
        return new DecisionAck(response.status(), hasSchema(response.body(), SCHEMA_ERROR),
                null, errorDetail(response.body()));
    }

    // ==================== Transport ====================

    private record WireResponse(int status, JsonNode body) {
        boolean isSuccess() { return status >= 200 && status < 300; }
    }

    private WireResponse call(HttpMethod method, URI uri, Object body, String bearerToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(SCIM_JSON, MediaType.APPLICATION_JSON));
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        if (hasText(bearerToken)) {
            headers.setBearerAuth(bearerToken);
        }
        log.debug("SARM {} {}", method, uri);
        try {
            ResponseEntity<byte[]> response =
                    restTemplate.exchange(uri, method, new HttpEntity<>(body, headers), byte[].class);
            return new WireResponse(response.getStatusCode().value(), parse(response.getBody()));
        } catch (HttpStatusCodeException e) {
            return new WireResponse(e.getStatusCode().value(), parse(e.getResponseBodyAsByteArray()));
        } catch (RestClientException e) {
            throw new SarmProtocolException("Could not reach the source system: " + e.getMessage(), e);
        }
    }

    private void requireSuccess(WireResponse response, String schema, String operation) {
        if (!response.isSuccess()) {
            String detail = errorDetail(response.body());
            throw new SarmProtocolException("Source system answered HTTP " + response.status() + " to "
                    + operation + (detail != null ? ": " + detail : "."));
        }
        if (!hasSchema(response.body(), schema)) {
            throw new SarmProtocolException("The " + operation + " response is not a SARM message (§10). "
                    + "Check that the base URL points at a SARM source system.");
        }
    }

    private JsonNode parse(byte[] body) {
        if (body == null || body.length == 0) {
            return null;
        }
        try {
            return objectMapper.readTree(body);
        } catch (IOException e) {
            return null; // Not JSON, so not a SARM body.
        }
    }

    private <T> T convert(JsonNode node, Class<T> type) {
        try {
            return objectMapper.convertValue(node, type);
        } catch (IllegalArgumentException e) {
            throw new SarmProtocolException("Malformed SARM message from the source system: " + e.getMessage(), e);
        }
    }

    private static boolean hasSchema(JsonNode body, String schema) {
        if (body == null) {
            return false;
        }
        for (JsonNode uri : body.path("schemas")) {
            if (schema.equals(uri.asText())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Human-readable error text. The SARM toolkit bridge nests its Error under "detail"
     * (FastAPI's default), so look there too. That is for display only: such a body is
     * still not a conformant, authoritative Error.
     */
    private static String errorDetail(JsonNode body) {
        if (body == null) {
            return null;
        }
        JsonNode detail = body.path("detail");
        if (detail.isObject()) {
            detail = detail.path("detail");
        }
        return detail.isTextual() ? detail.asText() : null;
    }

    private static URI uri(String baseUrl, String path) {
        return URI.create(baseUrl.replaceAll("/+$", "") + path);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}

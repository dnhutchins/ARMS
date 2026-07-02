package edu.virginia.arms.service;

import edu.virginia.arms.dto.response.SarmCapabilitiesRequest;
import edu.virginia.arms.dto.response.SarmCapabilitiesResponse;
import edu.virginia.arms.dto.response.SarmDecision;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.dto.response.SarmScopeItemListResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.List;

/**
 * HTTP client for SARM source system calls.
 * Per SARM spec §4.7 (Capability Exchange) and §4.3 (Scope Discovery).
 */
@Slf4j
@Service
public class SarmClient {

    private final RestTemplate restTemplate;

    @Autowired
    public SarmClient(RestTemplateBuilder builder) {
        this.restTemplate = builder.build();
    }

    /**
     * Perform the SARM capability exchange with the source system.
     * POSTs the AE's capabilities to {baseUrl}/sarm/v1/capabilities
     * and returns the SS's response.
     *
     * @param baseUrl       the source system's base URL (without path)
     * @param bearerToken   bearer token for authentication (may be null)
     * @return the source system's capabilities response
     * @throws RestClientException if the handshake fails
     */
    public SarmCapabilitiesResponse capabilitiesHandshake(String baseUrl, String bearerToken) {
        String url = baseUrl + "/sarm/v1/capabilities";
        SarmCapabilitiesRequest request = SarmCapabilitiesRequest.aeMinimal();

        log.info("SARM handshake: POST {} (AE minimal)", url);

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        if (bearerToken != null && !bearerToken.isBlank()) {
            headers.set("Authorization", "Bearer " + bearerToken);
        }

        HttpEntity<SarmCapabilitiesRequest> httpEntity = new HttpEntity<>(request, headers);

        SarmCapabilitiesResponse response = restTemplate.postForObject(
                url,
                httpEntity,
                SarmCapabilitiesResponse.class
        );

        if (response == null) {
            throw new RestClientException("Source system returned null response to capabilities handshake");
        }

        log.info("SARM handshake complete: conformanceLevel={}, events={}",
                response.getConformanceLevel(), response.getEvents());
        return response;
    }

    /**
     * Overload without bearer token for backward compatibility.
     */
    public SarmCapabilitiesResponse capabilitiesHandshake(String baseUrl) {
        return capabilitiesHandshake(baseUrl, null);
    }

    /**
     * Fetch all scope items from the source system via pagination.
     * Uses page size 1000 (the SARM source system's maximum) and loops
     * through pages until all items are retrieved.
     *
     * @param baseUrl the source system's base URL
     * @return list of all scope items
     */
    public List<SarmScopeItem> fetchScopeItems(String baseUrl) {
        return fetchScopeItems(baseUrl, null);
    }

    /**
     * Fetch all scope items from the source system via pagination with optional bearer token.
     */
    public List<SarmScopeItem> fetchScopeItems(String baseUrl, String bearerToken) {
        List<SarmScopeItem> allItems = new ArrayList<>();
        int startIndex = 1;
        int pageSize = 1000;

        while (true) {
            SarmScopeItemListResponse response = fetchScopeItems(baseUrl, startIndex, pageSize, bearerToken);
            List<SarmScopeItem> resources = response.getResources();
            if (resources == null || resources.isEmpty()) {
                break;
            }
            allItems.addAll(resources);

            // If we got fewer items than pageSize, we've reached the end
            if (resources.size() < pageSize) {
                break;
            }

            // If totalResults is available, stop when we've fetched all
            Integer total = response.getTotalResults();
            if (total != null && allItems.size() >= total) {
                break;
            }

            startIndex += pageSize;
        }

        return allItems;
    }

    /**
     * Fetch scope items from the source system with pagination.
     * GET {baseUrl}/sarm/v1/ScopeItems?startIndex=N&count=N
     *
     * @param baseUrl   the source system's base URL
     * @param startIndex 1-based start index
     * @param count     maximum number of items to return
     * @return paginated list response
     */
    public SarmScopeItemListResponse fetchScopeItems(String baseUrl, int startIndex, int count) {
        return fetchScopeItems(baseUrl, startIndex, count, null);
    }

    /**
     * Fetch scope items from the source system with pagination and optional bearer token.
     */
    public SarmScopeItemListResponse fetchScopeItems(String baseUrl, int startIndex, int count, String bearerToken) {
        String url = baseUrl + "/sarm/v1/ScopeItems?startIndex=" + startIndex + "&count=" + count;
        log.info("SARM scope discovery: GET {}", url);

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        if (bearerToken != null && !bearerToken.isBlank()) {
            headers.set("Authorization", "Bearer " + bearerToken);
        }

        HttpEntity<Void> httpEntity = new HttpEntity<>(headers);

        SarmScopeItemListResponse response = restTemplate.exchange(
                url,
                org.springframework.http.HttpMethod.GET,
                httpEntity,
                SarmScopeItemListResponse.class
        ).getBody();

        if (response == null) {
            throw new RestClientException("Source system returned null response to scope discovery");
        }

        log.info("SARM scope discovery: totalResults={}, returned={}",
                response.getTotalResults(), response.getResources() != null ? response.getResources().size() : 0);
        return response;
    }

    // ==================== Decision Notification (§5) ====================

    /**
     * Outcome of pushing a Decision to a Source System, interpreted per §5.4.
     * The body is authoritative (§10); {@code status} is a hint.
     */
    public record DecisionAck(int status, SarmDecision body) {
        /** 201: recorded synchronously; AE marks the item complete. */
        public boolean recorded() { return status == 201; }
        /** 200: idempotent replay; already recorded. */
        public boolean replayed() { return status == 200; }
        /** 202: accepted, acted on asynchronously; await a completion event. */
        public boolean async() { return status == 202; }
        /** 409: conflict; terminal until the request changes (do NOT blindly retry). */
        public boolean conflict() { return status == 409; }
        /** Whether the SS acknowledged the decision (2xx). */
        public boolean accepted() { return status >= 200 && status < 300; }
    }

    /**
     * Notify a Source System of a single recorded Decision (§5).
     * POST {baseUrl}/sarm/v1/Decisions
     *
     * Idempotency is keyed on the Decision "id" (§5.4): a retry MUST reuse the
     * same id so the SS can recognize it and respond 200 rather than duplicating.
     *
     * @param baseUrl     the source system's base URL (without path)
     * @param decision    the wire-format Decision (MUST carry no campaign ref)
     * @param bearerToken bearer token for authentication (may be null)
     * @return the acknowledgement, interpreted per §5.4
     */
    public DecisionAck sendDecision(String baseUrl, SarmDecision decision, String bearerToken) {
        String url = baseUrl + "/sarm/v1/Decisions";
        if (decision.getSchemas() == null || decision.getSchemas().isEmpty()) {
            decision.setSchemas(List.of(SarmDecision.SCHEMA));
        }
        log.info("SARM decision notification: POST {} (scopeItemId={}, decision={})",
                url, decision.getScopeItemId(), decision.getDecision());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        if (bearerToken != null && !bearerToken.isBlank()) {
            headers.set("Authorization", "Bearer " + bearerToken);
        }

        HttpEntity<SarmDecision> httpEntity = new HttpEntity<>(decision, headers);

        ResponseEntity<SarmDecision> response;
        try {
            response = restTemplate.exchange(
                    url,
                    org.springframework.http.HttpMethod.POST,
                    httpEntity,
                    SarmDecision.class
            );
        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            // 4xx/5xx carry meaning in §5.4 (e.g. 409 conflict, 400 undeclared value).
            // The body is authoritative (§10); surface the status rather than throwing.
            int errStatus = e.getStatusCode().value();
            SarmDecision body = null;
            try {
                body = e.getResponseBodyAs(SarmDecision.class);
            } catch (Exception ignored) {
                // Non-SARM body (transport/infrastructure) — leave body null (§10).
            }
            log.warn("SARM decision notification error: status={} (scopeItemId={})",
                    errStatus, decision.getScopeItemId());
            return new DecisionAck(errStatus, body);
        }

        int status = response.getStatusCode().value();
        log.info("SARM decision notification result: status={} (scopeItemId={})",
                status, decision.getScopeItemId());
        return new DecisionAck(status, response.getBody());
    }
}

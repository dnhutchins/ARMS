package edu.virginia.arms.service;

import edu.virginia.arms.dto.response.SarmCapabilitiesRequest;
import edu.virginia.arms.dto.response.SarmCapabilitiesResponse;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.dto.response.SarmScopeItemListResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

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
     * @param baseUrl the source system's base URL (without path)
     * @return the source system's capabilities response
     * @throws RestClientException if the handshake fails
     */
    public SarmCapabilitiesResponse capabilitiesHandshake(String baseUrl) {
        String url = baseUrl + "/sarm/v1/capabilities";
        SarmCapabilitiesRequest request = SarmCapabilitiesRequest.aeMinimal();

        log.info("SARM handshake: POST {} (AE minimal)", url);

        SarmCapabilitiesResponse response = restTemplate.postForObject(
                url,
                request,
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
     * Fetch all scope items from the source system via pagination.
     * Uses page size 1000 (the SARM source system's maximum) and loops
     * through pages until all items are retrieved.
     *
     * @param baseUrl the source system's base URL
     * @return list of all scope items
     */
    public List<SarmScopeItem> fetchScopeItems(String baseUrl) {
        List<SarmScopeItem> allItems = new ArrayList<>();
        int startIndex = 1;
        int pageSize = 1000;

        while (true) {
            SarmScopeItemListResponse response = fetchScopeItems(baseUrl, startIndex, pageSize);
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
        String url = baseUrl + "/sarm/v1/ScopeItems?startIndex=" + startIndex + "&count=" + count;
        log.info("SARM scope discovery: GET {}", url);

        SarmScopeItemListResponse response = restTemplate.getForObject(
                url,
                SarmScopeItemListResponse.class
        );

        if (response == null) {
            throw new RestClientException("Source system returned null response to scope discovery");
        }

        log.info("SARM scope discovery: totalResults={}, returned={}",
                response.getTotalResults(), response.getResources() != null ? response.getResources().size() : 0);
        return response;
    }
}

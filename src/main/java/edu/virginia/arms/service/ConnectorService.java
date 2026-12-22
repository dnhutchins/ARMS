package edu.virginia.arms.service;

import org.springframework.beans.factory.annotation.Value;
import edu.virginia.arms.security.SecretTokens;
import edu.virginia.arms.exception.ConnectorTestException;
import edu.virginia.arms.exception.SarmProtocolException;
import edu.virginia.arms.exception.DecisionNotificationException;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.RemediationDispatch;
import edu.virginia.arms.entity.SarmSourceConnector;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.dto.response.SarmDecision;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ConnectorRepository;
import edu.virginia.arms.repository.DecisionRepository;
import edu.virginia.arms.repository.RemediationDispatchRepository;
import edu.virginia.arms.repository.SarmSourceConnectorRepository;
import edu.virginia.arms.repository.ScopeItemRepository;
import edu.virginia.arms.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import edu.virginia.arms.dto.request.AuthSourceConnectorCreateRequest;
import edu.virginia.arms.dto.request.CertifierSourceConnectorCreateRequest;
import edu.virginia.arms.dto.request.ConnectorCreateRequest;
import edu.virginia.arms.dto.request.EmailConnectorCreateRequest;
import edu.virginia.arms.dto.request.SarmConnectorEditRequest;
import edu.virginia.arms.dto.request.SarmConnectorHandshakeRequest;
import edu.virginia.arms.dto.request.SarmSourceConnectorCreateRequest;
import edu.virginia.arms.dto.response.ConnectorResponse;
import edu.virginia.arms.dto.response.ScopeItemDelta;
import edu.virginia.arms.dto.response.ScopeItemDeltaItem;
import edu.virginia.arms.dto.response.SarmCapabilitiesResponse;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.entity.AuthSourceConnector;
import edu.virginia.arms.security.sso.SsoRegistrations;
import edu.virginia.arms.security.sso.SsoSettings;
import edu.virginia.arms.entity.CertifierSourceConnector;
import edu.virginia.arms.entity.EmailConnector;
import edu.virginia.arms.repository.AuthSourceConnectorRepository;
import edu.virginia.arms.repository.CertifierSourceConnectorRepository;
import edu.virginia.arms.repository.EmailConnectorRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;


/**
 * Service for managing source system connectors.
 * Handles connector CRUD and scope item discovery from source systems.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConnectorService {

    private final ConnectorRepository connectorRepository;
    private final SarmSourceConnectorRepository sarmSourceRepository;
    private final EmailConnectorRepository emailConnectorRepository;
    private final CertifierSourceConnectorRepository certifierSourceRepository;
    private final AuthSourceConnectorRepository authSourceRepository;
    private final ObjectMapper objectMapper;
    private final SarmClient sarmClient;
    private final ScopeItemRepository scopeItemRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final CampaignRepository campaignRepository;
    private final RemediationDispatchRepository remediationDispatchRepository;
    private final DecisionRepository decisionRepository;

    /** Public URL of this deployment; required for Source Systems to reach the event endpoint. */
    @Value("${arms.base-url:}")
    private String armsBaseUrl;

    @Transactional
    public SarmSourceConnector createSarmSourceConnector(SarmSourceConnector connector) {
        connector = sarmSourceRepository.save(connector);
        log.info("Created SARM source connector: {} (type: {})", connector.getName(), connector.getConnectorType());
        return connector;
    }

    /**
     * Register a new SARM source connector from a request DTO.
     */
    @Transactional
    public SarmSourceConnector registerConnector(ConnectorCreateRequest request) {
        // Check for duplicate name
        if (connectorRepository.findByNameAndDeletedAtIsNull(request.getName()).isPresent()) {
            throw new IllegalArgumentException("Connector with name '" + request.getName() + "' already exists.");
        }
        SarmSourceConnector connector = SarmSourceConnector.builder()
                .name(request.getName())
                .description(request.getDescription())
                .baseUrl(request.getBaseUrl())
                .authMethod(request.getAuthMethod() != null ? request.getAuthMethod() : "bearer")
                .credentials(normalizeJsonMap(request.getCredentials()))
                .config(normalizeJsonMap(request.getConfig()))
                .status(request.getStatus() != null ? SarmSourceConnector.Status.valueOf(request.getStatus()) : SarmSourceConnector.Status.ACTIVE)
                .conformanceLevel(1)
                .build();
        connector = sarmSourceRepository.save(connector);
        log.info("Registered connector: {} (type: SARM_SOURCE)", connector.getName());
        return connector;
    }

    /**
     * Register a new SARM source connector with bearer-token auth and immediately
     * perform the /capabilities handshake. On success, stores the handshake response
     * on the connector for admin review on the confirmation page.
     *
     * @param request the simplified handshake registration request
     * @return the connector (with pendingHandshakeResponse set if handshake succeeded)
     */
    @Transactional
    public SarmSourceConnector registerWithHandshake(SarmConnectorHandshakeRequest request) {
        // Check for duplicate name
        if (connectorRepository.findByNameAndDeletedAtIsNull(request.getName()).isPresent()) {
            throw new IllegalArgumentException("Connector with name '" + request.getName() + "' already exists.");
        }

        // Create the connector with HANDSHAKING status
        SarmSourceConnector connector = SarmSourceConnector.builder()
                .name(request.getName())
                .baseUrl(request.getBaseUrl())
                .bearerToken(request.getBearerToken())
                .authMethod("bearer")
                .status(Connector.Status.valueOf(request.getStatus() != null ? request.getStatus() : "ACTIVE"))
                .conformanceLevel(1)
                .build();

        connector = sarmSourceRepository.save(connector);
        log.info("Registered connector: {} (type: SARM_SOURCE) — performing handshake", connector.getName());

        // A failure rolls the registration back, so no half-configured connector is left.
        exchangeCapabilities(connector);
        return sarmSourceRepository.save(connector);
    }

    /**
     * Run the capability exchange (§4.7) and hold the source's answer for the admin to review.
     *
     * <p>When ARMS knows its public URL it declares a return channel, which is what lets a
     * source process decisions asynchronously. The channel carries a token unique to this
     * source: ARMS keeps only its hash, and uses it both to authenticate inbound events and to
     * tell which source sent them. Every exchange issues a new token.</p>
     */
    private SarmCapabilitiesResponse exchangeCapabilities(SarmSourceConnector connector) {
        String eventToken = null;
        Map<String, Object> returnChannel = null;
        if (armsBaseUrl != null && !armsBaseUrl.isBlank()) {
            eventToken = SecretTokens.generate();
            returnChannel = Map.of(
                    "type", "webhook",
                    "url", armsBaseUrl.replaceAll("/+$", "") + "/sarm/v1/events",
                    "authorization", Map.of("scheme", "Bearer", "token", eventToken));
        } else {
            log.warn("arms.base-url is not set: declaring no return channel, so {} must stay synchronous",
                    connector.getName());
        }

        SarmCapabilitiesResponse response = sarmClient.capabilitiesHandshake(
                connector.getBaseUrl(), connector.getBearerToken(), returnChannel);

        connector.setEventTokenHash(eventToken != null ? SecretTokens.sha256Hex(eventToken) : null);
        connector.setConformanceLevel(response.getConformanceLevel());
        connector.setLastSyncStatus("handshake_ok");
        connector.setLastSyncAt(Instant.now());

        Map<String, Object> pending = new HashMap<>();
        pending.put("conformanceLevel", response.getConformanceLevel());
        pending.put("supportsAsync", response.getSupportsAsync());
        pending.put("supportsConditionalGet", response.getSupportsConditionalGet());
        pending.put("events", response.getEvents());
        pending.put("signing", response.getSigning());
        connector.setPendingHandshakeResponse(pending);
        return response;
    }

    /**
     * Delete a connector that was created during the handshake flow but never confirmed.
     * Called when the admin cancels the handshake confirmation.
     */
    @Transactional
    public void deletePendingHandshakeConnector(UUID id) {
        SarmSourceConnector connector = getSarmSourceConnector(id);
        connector.softDelete();
        sarmSourceRepository.save(connector);
        log.info("Deleted pending handshake connector: {}", connector.getName());
    }

    /**
     * Update an existing SARM source connector.
     */
    @Transactional
    public SarmSourceConnector updateConnector(UUID id, ConnectorCreateRequest request) {
        SarmSourceConnector connector = getSarmSourceConnector(id);
        connector.setName(request.getName());
        connector.setDescription(request.getDescription());
        connector.setBaseUrl(request.getBaseUrl());
        if (request.getAuthMethod() != null) {
            connector.setAuthMethod(request.getAuthMethod());
        }
        if (request.getCredentials() != null) {
            connector.setCredentials(normalizeJsonMap(request.getCredentials()));
        }
        if (request.getConfig() != null) {
            connector.setConfig(normalizeJsonMap(request.getConfig()));
        }
        if (request.getStatus() != null) {
            connector.setStatus(SarmSourceConnector.Status.valueOf(request.getStatus()));
        }
        connector = sarmSourceRepository.save(connector);
        log.info("Updated connector: {}", connector.getName());
        return connector;
    }

    /**
     * Update a SARM source connector with the simplified edit form fields.
     * Only updates name, base URL, bearer token, and status.
     */
    @Transactional
    public SarmSourceConnector updateSarmConnector(UUID id, SarmConnectorEditRequest request) {
        SarmSourceConnector connector = getSarmSourceConnector(id);
        connector.setName(request.getName());
        connector.setBaseUrl(request.getBaseUrl());
        if (request.getBearerToken() != null && !request.getBearerToken().isBlank()) {
            connector.setBearerToken(request.getBearerToken());
        }
        if (request.getStatus() != null) {
            connector.setStatus(SarmSourceConnector.Status.valueOf(request.getStatus()));
        }
        connector = sarmSourceRepository.save(connector);
        log.info("Updated SARM connector: {}", connector.getName());
        return connector;
    }

    /**
     * Soft delete a connector (any type).
     */
    @Transactional
    public SarmSourceConnector softDeleteConnector(UUID id) {
        SarmSourceConnector connector = getSarmSourceConnector(id);
        connector.softDelete();
        connector = sarmSourceRepository.save(connector);
        log.info("Soft deleted connector: {}", connector.getName());
        return connector;
    }

    @Transactional(readOnly = true)
    public SarmSourceConnector getSarmSourceConnector(UUID id) {
        return sarmSourceRepository.findById(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("SARM Source Connector", id.toString()));
    }

    @Transactional(readOnly = true)
    public List<SarmSourceConnector> listSarmSourceConnectors() {
        return sarmSourceRepository.findByActiveTrueAndDeletedAtIsNull();
    }

    @Transactional(noRollbackFor = SarmProtocolException.class)
    public SarmSourceConnector testConnector(UUID id) {
        SarmSourceConnector connector = getSarmSourceConnector(id);
        try {
            // One item is enough to prove reachability, credentials, and that this is SARM.
            sarmClient.fetchScopeItemPage(connector.getBaseUrl(), 1, 1, connector.getBearerToken());
        } catch (SarmProtocolException e) {
            recordSyncFailure(connector, "test_failed", e);
            throw e;
        }
        connector.setLastSyncStatus("connected");
        connector.setLastSyncAt(Instant.now());
        return sarmSourceRepository.save(connector);
    }

    // ==================== SARM Handshake & Discovery ====================

    /**
     * Register a new SARM source connector from a request DTO.
     */
    @Transactional
    public SarmSourceConnector registerSarmConnector(SarmSourceConnectorCreateRequest request) {
        if (connectorRepository.findByNameAndDeletedAtIsNull(request.getName()).isPresent()) {
            throw new IllegalArgumentException("Connector with name '" + request.getName() + "' already exists.");
        }
        SarmSourceConnector connector = SarmSourceConnector.builder()
                .name(request.getName())
                .description(request.getDescription())
                .baseUrl(request.getBaseUrl())
                .status(SarmSourceConnector.Status.ACTIVE)
                .build();
        connector = sarmSourceRepository.save(connector);
        log.info("Registered SARM source connector: {}", connector.getName());
        return connector;
    }

    /**
     * Perform the SARM capability exchange (handshake) with the source system.
     * POSTs the AE's minimal capabilities to {baseUrl}/sarm/v1/capabilities
     * and stores the source system's response on the connector entity.
     *
     * @param id the connector to handshake with
     * @return the source system's capabilities response
     */
    @Transactional(noRollbackFor = SarmProtocolException.class)
    public SarmCapabilitiesResponse performHandshake(UUID id) {
        SarmSourceConnector connector = getSarmSourceConnector(id);
        try {
            return exchangeCapabilities(connector);
        } catch (SarmProtocolException e) {
            recordSyncFailure(connector, "handshake_failed", e);
            throw e;
        }
    }

    /** Record why a call to the source failed; callers use noRollbackFor so this is kept. */
    private void recordSyncFailure(SarmSourceConnector connector, String stage, Exception e) {
        String status = stage + ": " + e.getMessage();
        connector.setLastSyncStatus(status.length() > 255 ? status.substring(0, 255) : status);
        connector.setLastSyncAt(Instant.now());
        sarmSourceRepository.save(connector);
        log.error("{} for connector {}: {}", stage, connector.getName(), e.getMessage());
    }

    /**
     * Store the handshake confirmation results (called after admin reviews and accepts).
     * Uses the handshake response stored during performHandshake.
     */
    @Transactional
    public SarmSourceConnector confirmHandshake(UUID id) {
        SarmSourceConnector connector = getSarmSourceConnector(id);
        Map<String, Object> pending = connector.getPendingHandshakeResponse();
        if (pending == null) {
            throw new IllegalStateException("No pending handshake response for connector " + id
                    + ". Perform handshake first.");
        }

        Integer conformanceLevel = (Integer) pending.get("conformanceLevel");
        List<String> events = (List<String>) pending.get("events");

        connector.setConformanceLevel(conformanceLevel);
        if (events != null && !events.isEmpty()) {
            connector.setAcceptedEvents(new ArrayList<>(events));
        }
        Map<String, Object> config = new HashMap<>(connector.getConfig() != null ? connector.getConfig() : Map.of());
        config.put("supportsAsync", pending.get("supportsAsync"));
        config.put("supportsConditionalGet", pending.get("supportsConditionalGet"));
        connector.setConfig(config);
        connector.setLastSyncStatus("confirmed");
        connector.setLastSyncAt(Instant.now());
        // Activate the connector after handshake confirmation
        connector.setStatus(SarmSourceConnector.Status.ACTIVE);
        // Clear the transient handshake response
        connector.setPendingHandshakeResponse(null);
        connector = sarmSourceRepository.save(connector);
        log.info("Handshake confirmed for connector {}: conformance={}, events={}",
                connector.getName(), conformanceLevel, events);
        return connector;
    }

    /**
     * Fetch the campaign's scope from its SARM source and apply it in one step. The web UI
     * does the same in two, with a review of the delta in between.
     *
     * @return the number of items the source listed
     */
    @Transactional(noRollbackFor = SarmProtocolException.class)
    public int syncCampaign(UUID campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", campaignId.toString()));
        SarmSourceConnector connector = campaign.getSarmSourceConnector();
        if (connector == null) {
            throw new IllegalStateException("Campaign has no SARM source connector configured");
        }

        SarmClient.ScopeSnapshot scope;
        try {
            scope = sarmClient.fetchScope(connector.getBaseUrl(), connector.getBearerToken());
        } catch (SarmProtocolException e) {
            recordSyncFailure(connector, "retrieve_failed", e);
            throw e;
        }

        applyScopeItemDelta(campaignId, computeScopeItemDelta(campaignId, scope));
        int count = confirmScopeItems(campaignId, scope.items());
        connector.setLastSyncStatus("retrieved: " + count + " items");
        connector.setLastSyncAt(Instant.now());
        sarmSourceRepository.save(connector);
        return count;
    }

    /**
     * Stash the Source-System-declared decision prompt and the value->label map for
     * the declared decisionOptions into contextData so the certifier UI can present the
     * SS's own labels and question (§3.3.1) instead of ARMS-invented text. The
     * authoritative option *values* are stored separately on ScopeItem.decisionOptions.
     */
    private void putDecisionMeta(Map<String, Object> contextData, SarmScopeItem sarmItem) {
        if (sarmItem.getDecisionPrompt() != null) {
            contextData.put("_decisionPrompt", sarmItem.getDecisionPrompt());
        }
        if (sarmItem.getDecisionOptions() != null) {
            Map<String, String> labels = new LinkedHashMap<>();
            for (SarmScopeItem.SarmDecisionOption o : sarmItem.getDecisionOptions()) {
                labels.put(o.getValue(), o.getLabel() != null ? o.getLabel() : o.getValue());
            }
            contextData.put("_decisionOptionLabels", labels);
        }
    }

    /**
     * Return a copy of a contextData map with ARMS-internal keys removed. Internal keys are
     * prefixed with an underscore (e.g. {@code _decisionPrompt}, {@code _decisionOptionLabels})
     * and are injected locally by {@link #putDecisionMeta}; they never originate from the
     * Source System, so they must be excluded when diffing stored vs. freshly-retrieved items.
     */
    private Map<String, Object> stripInternalKeys(Map<String, Object> contextData) {
        if (contextData == null || contextData.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> cleaned = new HashMap<>();
        for (Map.Entry<String, Object> e : contextData.entrySet()) {
            if (e.getKey() != null && e.getKey().startsWith("_")) {
                continue;
            }
            cleaned.put(e.getKey(), e.getValue());
        }
        return cleaned;
    }

    /**
     * Update an existing ScopeItem with fresh data from a SARM source item.
     * Preserves decision status and decision entity reference.
     */
    private void updateScopeItemFromSarm(ScopeItem existing, SarmScopeItem sarmItem, Campaign campaign) {
        Map<String, Object> contextData = new HashMap<>();
        if (sarmItem.getContextData() != null) {
            contextData.putAll(sarmItem.getContextData());
        }
        putDecisionMeta(contextData, sarmItem);

        existing.setSubjectType("user_access");
        existing.setSubjectId(sarmItem.getSubjectId());
        existing.setSubjectLabel(sarmItem.getSubjectLabel());
        existing.setResourceId(sarmItem.getResourceId());
        existing.setResourceLabel(sarmItem.getResourceLabel());
        // Follow a changed hint, but keep an assignment that was overridden in ARMS (§3.3).
        if (Objects.equals(existing.getAssignedCertifierId(), existing.getCertifierHint())) {
            existing.setAssignedCertifierId(sarmItem.getCertifierHint());
        }
        existing.setCertifierHint(sarmItem.getCertifierHint());
        existing.setContextData(contextData);
        existing.setDecisionOptions(optionValues(sarmItem));
        existing.setReportedLastSync(true);
        if (existing.getDueDate() == null) {
            existing.setDueDate(Instant.now().plusSeconds(7 * 86400L));
        }
        // Source-of-truth reconciliation (SARM §4). The Source System is authoritative
        // for what is OUTSTANDING. Because the SS re-returned this item in ScopeItems,
        // it is still outstanding there — the local decision did not (or has not yet)
        // cleared it. A stale local "decided" state MUST NOT suppress it, so we re-open
        // the item and return it to the certifier pool.
        //
        // Decision history is preserved: Decision rows are independent entities keyed by
        // scopeItemId, so we only clear the item's current-decision pointer and reset its
        // workflow state — the audit trail (and the /scope-items/{id} decision list) is intact.
        //
        // The one exception is an async remediation still in flight: the SS accepted the
        // decision with 202 and we are awaiting a remediation.confirmed event (§5.4). While
        // that dispatch is open the SS may still list the item transiently, and re-opening
        // would risk a duplicate decision. In that case we leave the decided state alone.
        if (existing.isDecided()) {
            if (hasOpenAsyncDispatch(existing)) {
                log.debug("Scope item {} (source {}) still decided: async remediation in flight (awaiting "
                        + "remediation.confirmed); not re-opening despite source re-listing it",
                        existing.getId(), existing.getSourceId());
            } else {
                log.info("Re-opening scope item {} (source {}): source system still reports it outstanding; "
                        + "invalidating stale local decision state (decision history preserved)",
                        existing.getId(), existing.getSourceId());
                existing.setDecision(null);
                existing.setStatus("pending");
                existing.setReminderCount(0);
                existing.setDueDate(Instant.now().plusSeconds(7 * 86400L));
            }
        } else {
            existing.setStatus("pending");
            existing.setReminderCount(0);
        }
    }

    /** Values the Source System declared, in its order. SarmClient drops items with none (§3.3.1). */
    private static List<String> optionValues(SarmScopeItem item) {
        return item.getDecisionOptions().stream().map(SarmScopeItem.SarmDecisionOption::getValue).toList();
    }

    /**
     * Whether the item has a {@link RemediationDispatch} that was accepted
     * asynchronously (HTTP 202) and is still awaiting a {@code remediation.confirmed}
     * event (§5.4). While such a dispatch is open, the Source System may still
     * transiently list the item in ScopeItems; re-opening it during a re-sync would
     * risk submitting a duplicate decision, so callers should leave the decided state
     * intact until the async loop closes (or the SS stops listing the item).
     */
    private boolean hasOpenAsyncDispatch(ScopeItem item) {
        return remediationDispatchRepository
                .findByScopeItemId(item.getId(), org.springframework.data.domain.PageRequest.of(0, 20))
                .getContent().stream()
                .anyMatch(d -> "dispatched".equals(d.getStatus()) || "pending".equals(d.getStatus()));
    }

    /**
     * Whether the item carries any local decision record (current decision pointer or
     * historical {@link Decision} rows). Such items are retained rather than soft-deleted
     * when the Source System stops listing them, so their attestation evidence survives.
     */
    private boolean hasDecisionRecord(ScopeItem item) {
        if (item.getDecision() != null) {
            return true;
        }
        return !decisionRepository.findByScopeItemId(item.getId()).isEmpty();
    }

    /**
     * Map a SARM wire-format scope item to a local ScopeItem entity.
     * Associates with campaign only (scope items are at the campaign level).
     */
    private ScopeItem mapSarmItemToScopeItem(SarmScopeItem sarmItem, Campaign campaign) {
        Map<String, Object> contextData = new HashMap<>();
        if (sarmItem.getContextData() != null) {
            contextData.putAll(sarmItem.getContextData());
        }
        putDecisionMeta(contextData, sarmItem);

        return ScopeItem.builder()
                .campaign(campaign)
                .sourceId(sarmItem.getId())
                .subjectType("user_access")
                .subjectId(sarmItem.getSubjectId())
                .subjectLabel(sarmItem.getSubjectLabel())
                .resourceId(sarmItem.getResourceId())
                .resourceLabel(sarmItem.getResourceLabel())
                .certifierHint(sarmItem.getCertifierHint())
                .assignedCertifierId(sarmItem.getCertifierHint())
                .contextData(contextData)
                .decisionOptions(optionValues(sarmItem))
                .dueDate(java.time.Instant.now().plusSeconds(7 * 86400L))
                .status("pending")
                .build();
    }

    /**
     * Discard (soft-delete) all scope items retrieved for a campaign.
     *
     * @param campaignId the campaign whose items should be discarded
     */
    @Transactional
    public void discardScopeItems(UUID campaignId) {
        List<ScopeItem> items = scopeItemRepository.findByCampaignId(campaignId);
        items.forEach(ScopeItem::softDelete);
        scopeItemRepository.saveAll(items);
        log.info("Discarded {} scope items for campaign {}", items.size(), campaignId);
    }

    // ==================== Campaign-Centric Scope Item Retrieval ====================

    /**
     * Fetch scope items from a campaign's connected SARM source for review.
     * Does NOT persist items — returns raw SARM DTOs for display in the review UI.
     *
     * @param campaignId the campaign whose connected SARM source to query
     * @return list of scope items from the source system
     */
    @Transactional(readOnly = true)
    public SarmClient.ScopeSnapshot fetchScopeItemsForCampaign(UUID campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", campaignId.toString()));

        SarmSourceConnector connector = campaign.getSarmSourceConnector();
        if (connector == null) {
            throw new IllegalStateException("Campaign has no SARM source connector configured");
        }

        return sarmClient.fetchScope(connector.getBaseUrl(), connector.getBearerToken());
    }

    /**
     * Confirm and persist scope items that were previously fetched for review.
     * Upserts by source ID — updates existing items (preserving decisions) or inserts new ones.
     *
     * @param campaignId the campaign to associate items with
     * @param sarmItems  the reviewed scope items to persist
     * @return count of confirmed items
     */
    @Transactional
    public int confirmScopeItems(UUID campaignId, List<SarmScopeItem> sarmItems) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", campaignId.toString()));

        int added = 0, updated = 0;
        for (SarmScopeItem sarmItem : sarmItems) {
            // Live row first; otherwise revive the newest soft-deleted one, keeping its history.
            Optional<ScopeItem> existing = scopeItemRepository.findLiveBySourceId(campaignId, sarmItem.getId())
                    .or(() -> scopeItemRepository.findAllBySourceId(campaignId, sarmItem.getId()).stream().findFirst());
            if (existing.isPresent()) {
                ScopeItem item = existing.get();
                item.setDeletedAt(null);
                updateScopeItemFromSarm(item, sarmItem, campaign);
                scopeItemRepository.save(item);
                updated++;
            } else {
                scopeItemRepository.save(mapSarmItemToScopeItem(sarmItem, campaign));
                added++;
            }
        }

        log.info("Confirmed {} scope items for campaign {}: {} added, {} updated",
                sarmItems.size(), campaignId, added, updated);
        return added + updated;
    }

    // ==================== Decision Notification (§5) ====================

    /**
     * Notify the campaign's SARM source system of a recorded {@link Decision} (§5).
     *
     * <p><b>Notify-first architecture.</b> Unlike the earlier fail-soft behaviour,
     * this method is authoritative: the Source System decides whether the decision
     * is accepted. The caller MUST invoke this <em>before</em> persisting the local
     * decision and MUST only persist if this method returns normally.</p>
     *
     * <ul>
     *   <li><b>201 recorded / 200 idempotent replay</b> — source acted synchronously;
     *       returns a confirmed {@link RemediationDispatch}.</li>
     *   <li><b>202 accepted</b> — source will act asynchronously; returns a dispatched
     *       {@link RemediationDispatch} awaiting a {@code remediation.confirmed} event (§5.4).</li>
     *   <li><b>409 conflict / 400 undeclared value / other non-2xx</b> — throws
     *       {@link edu.virginia.arms.exception.DecisionNotificationException}; the local
     *       decision MUST NOT be recorded.</li>
     *   <li><b>Transport/infrastructure error</b> — throws
     *       {@link edu.virginia.arms.exception.DecisionNotificationException}; the local
     *       decision MUST NOT be recorded.</li>
     * </ul>
     *
     * <p>If the campaign has no SARM source connector, or the item has no opaque
     * source id, there is no Source System to confirm with; the method returns
     * {@code null} and the caller records the decision locally without notification
     * (e.g. manually-managed campaigns).</p>
     *
     * <p>The wire {@link SarmDecision} carries NO campaign reference (§1.4, §3.4).
     * The Decision {@code id}/idempotency key is reused on retries (§5.4), and
     * {@code scopeItemId} is the opaque SOURCE id, not the AE's internal UUID. The
     * returned dispatch is persisted here so it commits atomically with the caller's
     * decision; on failure nothing is persisted (the caller's transaction rolls back).</p>
     *
     * @param item     the local scope item the decision was made on
     * @param decision the (not-yet-persisted) decision to notify the source of
     * @return the persisted {@link RemediationDispatch} on confirmation, or {@code null}
     *         if no SARM source is configured for the campaign
     * @throws edu.virginia.arms.exception.DecisionNotificationException if the source
     *         rejects the decision or is unreachable
     */
    public RemediationDispatch dispatchDecision(ScopeItem item, Decision decision) {
        Campaign campaign = item.getCampaign();
        if (campaign == null) {
            return null;
        }
        SarmSourceConnector connector = campaign.getSarmSourceConnector();
        if (connector == null) {
            log.debug("Campaign {} has no SARM source connector; recording decision for item {} without notification",
                    campaign.getId(), item.getId());
            return null;
        }
        if (item.getSourceId() == null || item.getSourceId().isBlank()) {
            log.debug("Scope item {} has no source id; recording decision without notification", item.getId());
            return null;
        }

        // The idempotency key is the Decision id on the wire (§5.4), stable across retries.
        String decisionId = decision.getIdempotencyKey();
        String decidedAt = decision.getDecidedAt().toString();

        SarmDecision wire = SarmDecision.builder()
                .schemas(List.of(SarmDecision.SCHEMA))
                .id(decisionId)
                // No "meta": §3.1 asks for one, but decision.schema.json makes it optional and
                // the SARM toolkit bridge answers 400 to it (it expects meta.resource_type).
                .scopeItemId(item.getSourceId())
                .decision(decision.getDecision())
                .certifierId(decision.getCertifierId())
                .decidedAt(decidedAt)
                .channel(decision.getChannel())
                .comment(decision.getComment())
                .delegatedFrom(decision.getDelegatedFrom())
                .build();

        SarmClient.DecisionAck ack;
        try {
            ack = sarmClient.sendDecision(connector.getBaseUrl(), wire, connector.getBearerToken());
        } catch (SarmProtocolException e) {
            throw new DecisionNotificationException(e.getMessage()
                    + " No decision was recorded; please try again.", 0, e);
        }

        String reason = ack.detail() != null ? " It said: " + ack.detail() : "";
        if (ack.refused()) {
            // 400/409 with a SARM Error are terminal for this request (§5.4).
            throw new DecisionNotificationException("The source system refused this decision (HTTP "
                    + ack.status() + "). No decision was recorded." + reason, ack.status());
        }
        if (!ack.completed() && !ack.async()) {
            // Includes a 2xx without a Decision body, which is not a SARM answer (§10).
            throw new DecisionNotificationException("The source system did not confirm this decision (HTTP "
                    + ack.status() + "). No decision was recorded; please try again." + reason, ack.status());
        }
        String held = ack.held().getDecision();
        if (held != null && !held.equals(decision.getDecision())) {
            // The returned body is authoritative (§5.3, §10): the source kept another decision.
            throw new DecisionNotificationException("The source system already holds a different decision, '"
                    + held + "', for this item. No decision was recorded.", 409);
        }

        Map<String, Object> response = new HashMap<>();
        response.put("httpStatus", ack.status());
        RemediationDispatch dispatch = RemediationDispatch.builder()
                .scopeItemId(item.getId())
                .campaignId(campaign.getId())
                .connectorId(connector.getId())
                .sourceScopeItemId(item.getSourceId())
                .wireDecisionId(decisionId)
                .triggeringDecision(decision.getDecision())
                .target(connector.getBaseUrl())
                .action("sarm.decision")
                .build();
        if (ack.async()) {
            dispatch.dispatch(); // Awaits remediation.confirmed on the return channel (§5.4).
            dispatch.setResponseData(response);
            if (connector.getEventTokenHash() == null) {
                log.warn("{} answered 202 but was never given a return channel; completion cannot be reported",
                        connector.getName());
            }
        } else {
            dispatch.confirm(response);
        }
        return remediationDispatchRepository.save(dispatch);
    }

    // ==================== Scope Item Delta ====================

    /**
     * Compute the delta between locally persisted scope items and the source system's current data.
     * This is used to show the admin what will change before applying a sync.
     *
     * @param campaignId  the campaign to compare against
     * @param sourceItems the fresh items from the source system
     * @return a ScopeItemDelta describing new, removed, and changed items
     */
    @Transactional(readOnly = true)
    public ScopeItemDelta computeScopeItemDelta(UUID campaignId, SarmClient.ScopeSnapshot scope) {
        List<SarmScopeItem> sourceItems = scope.items();
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", campaignId.toString()));

        // Build set of source IDs from the fresh fetch
        Set<String> sourceIdSet = new HashSet<>();
        for (SarmScopeItem item : sourceItems) {
            sourceIdSet.add(item.getId());
        }

        // Load existing (non-deleted) items for this campaign
        List<ScopeItem> existingItems = scopeItemRepository.findByCampaignId(campaignId);
        Map<String, ScopeItem> existingBySourceId = new HashMap<>();
        for (ScopeItem existing : existingItems) {
            if (existing.getSourceId() != null && existing.getDeletedAt() == null) {
                existingBySourceId.put(existing.getSourceId(), existing);
            }
        }

        // Classify items
        List<ScopeItemDeltaItem> newItems = new ArrayList<>();
        List<ScopeItemDeltaItem> removedItems = new ArrayList<>();
        List<ScopeItemDeltaItem> retainedItems = new ArrayList<>();
        List<ScopeItemDeltaItem> changedItems = new ArrayList<>();
        List<ScopeItemDeltaItem> unchangedItems = new ArrayList<>();

        // Items in source but not in ARMS = NEW
        for (SarmScopeItem sarmItem : sourceItems) {
            ScopeItem existing = existingBySourceId.get(sarmItem.getId());
            if (existing == null) {
                newItems.add(buildNewDeltaItem(sarmItem));
            } else {
                // Item exists in both — check for field-level changes
                Map<String, ScopeItemDeltaItem.FieldDelta> fieldDeltas = computeFieldDeltas(existing, sarmItem, campaign);
                if (fieldDeltas == null) fieldDeltas = new HashMap<>();
                // Source-of-truth (§4): the SS still lists this item, so it is still
                // OUTSTANDING. If the local copy is decided (and no async remediation is
                // in flight), flag a status re-open so the sync does not silently classify
                // it as "unchanged" and skip it — the stale decision must be invalidated.
                if (existing.isDecided() && !hasOpenAsyncDispatch(existing)) {
                    fieldDeltas.put("status", ScopeItemDeltaItem.FieldDelta.builder()
                            .field("Status")
                            .oldValue("decided")
                            .newValue("pending (re-open — still outstanding at source)")
                            .build());
                }
                ScopeItemDeltaItem deltaItem = buildCommonDeltaItem(sarmItem, existing);
                deltaItem.setFieldChanges(!fieldDeltas.isEmpty() ? Map.copyOf(fieldDeltas) : Map.of());
                if (!fieldDeltas.isEmpty()) {
                    changedItems.add(deltaItem);
                } else {
                    unchangedItems.add(deltaItem);
                }
            }
        }

        // Items in ARMS but not in source. Those with local decision history are RETAINED
        // (consistent with local state — not a change, not soft-deleted); the rest are REMOVED
        // (will be soft-deleted). An item the source still lists but sent malformed is in
        // neither: it stays in scope and its local copy is left as it is.
        List<ScopeItemDeltaItem> malformedItems = new ArrayList<>();
        for (ScopeItem existing : existingItems) {
            if (existing.getSourceId() != null && existing.getDeletedAt() == null
                    && !sourceIdSet.contains(existing.getSourceId())) {
                if (scope.malformedIds().contains(existing.getSourceId())) {
                    malformedItems.add(buildRemovedDeltaItem(existing));
                } else if (hasDecisionRecord(existing)) {
                    retainedItems.add(buildRemovedDeltaItem(existing));
                } else {
                    removedItems.add(buildRemovedDeltaItem(existing));
                }
            }
        }

        ScopeItemDelta delta = ScopeItemDelta.builder()
                .newItems(newItems)
                .removedItems(removedItems)
                .retainedItems(retainedItems)
                .changedItems(changedItems)
                .unchangedItems(unchangedItems)
                .malformedItems(malformedItems)
                .build();

        log.info("Delta for campaign {}: {} new, {} removed, {} retained, {} changed, {} unchanged, {} malformed at source",
                campaignId, newItems.size(), removedItems.size(), retainedItems.size(),
                changedItems.size(), unchangedItems.size(), scope.malformedIds().size());
        return delta;
    }

    /**
     * Compute field-level differences between a local ScopeItem and a fresh SARM source item.
     */
    private Map<String, ScopeItemDeltaItem.FieldDelta> computeFieldDeltas(ScopeItem existing, SarmScopeItem sarmItem, Campaign campaign) {
        Map<String, ScopeItemDeltaItem.FieldDelta> deltas = new HashMap<>();

        // subjectId
        if (!Objects.equals(existing.getSubjectId(), sarmItem.getSubjectId())) {
            deltas.put("subjectId", ScopeItemDeltaItem.FieldDelta.builder()
                    .field("Subject ID").oldValue(existing.getSubjectId()).newValue(sarmItem.getSubjectId()).build());
        }

        // subjectLabel
        if (!Objects.equals(existing.getSubjectLabel(), sarmItem.getSubjectLabel())) {
            deltas.put("subjectLabel", ScopeItemDeltaItem.FieldDelta.builder()
                    .field("Subject Label").oldValue(existing.getSubjectLabel()).newValue(sarmItem.getSubjectLabel()).build());
        }

        // resourceId
        if (!Objects.equals(existing.getResourceId(), sarmItem.getResourceId())) {
            deltas.put("resourceId", ScopeItemDeltaItem.FieldDelta.builder()
                    .field("Resource ID").oldValue(existing.getResourceId()).newValue(sarmItem.getResourceId()).build());
        }

        // resourceLabel
        if (!Objects.equals(existing.getResourceLabel(), sarmItem.getResourceLabel())) {
            deltas.put("resourceLabel", ScopeItemDeltaItem.FieldDelta.builder()
                    .field("Resource Label").oldValue(existing.getResourceLabel()).newValue(sarmItem.getResourceLabel()).build());
        }

        // certifierHint
        if (!Objects.equals(existing.getCertifierHint(), sarmItem.getCertifierHint())) {
            deltas.put("certifierHint", ScopeItemDeltaItem.FieldDelta.builder()
                    .field("Certifier Hint").oldValue(existing.getCertifierHint()).newValue(sarmItem.getCertifierHint()).build());
        }

        // contextData (compare JSON content). The locally-stored contextData is enriched
        // with ARMS-internal keys (prefixed with '_', e.g. _decisionPrompt / _decisionOptionLabels
        // added by putDecisionMeta). Those never come from the source, so comparing the raw
        // stored map against the fresh source payload would always report a spurious change.
        // Strip the internal keys from both sides before diffing (§3.3.1).
        Map<String, Object> oldContext = stripInternalKeys(existing.getContextData());
        Map<String, Object> newContext = stripInternalKeys(sarmItem.getContextData());
        if (!oldContext.equals(newContext)) {
            deltas.put("contextData", ScopeItemDeltaItem.FieldDelta.builder()
                    .field("Context Data").oldValue(formatMap(oldContext)).newValue(formatMap(newContext)).build());
        }

        // decisionOptions
        List<String> oldOptions = existing.getDecisionOptions() != null ? existing.getDecisionOptions() : List.of();
        List<String> newOptions = sarmItem.getDecisionOptions() != null
                ? sarmItem.getDecisionOptions().stream().map(SarmScopeItem.SarmDecisionOption::getValue).toList()
                : List.of();
        if (!oldOptions.equals(newOptions)) {
            deltas.put("decisionOptions", ScopeItemDeltaItem.FieldDelta.builder()
                    .field("Decision Options").oldValue(oldOptions).newValue(newOptions).build());
        }

        return deltas;
    }

    private ScopeItemDeltaItem buildNewDeltaItem(SarmScopeItem sarmItem) {
        return ScopeItemDeltaItem.builder()
                .sourceId(sarmItem.getId())
                .subjectLabel(sarmItem.getSubjectLabel())
                .subjectId(sarmItem.getSubjectId())
                .resourceLabel(sarmItem.getResourceLabel())
                .resourceId(sarmItem.getResourceId())
                .certifierHint(sarmItem.getCertifierHint())
                .sourceContextData(sarmItem.getContextData())
                .sourceDecisionOptions(sarmItem.getDecisionOptions())
                .build();
    }

    private ScopeItemDeltaItem buildRemovedDeltaItem(ScopeItem existing) {
        return ScopeItemDeltaItem.builder()
                .sourceId(existing.getSourceId())
                .subjectLabel(existing.getSubjectLabel())
                .subjectId(existing.getSubjectId())
                .resourceLabel(existing.getResourceLabel())
                .resourceId(existing.getResourceId())
                .certifierHint(existing.getCertifierHint())
                .localStatus(existing.getStatus())
                .localDecision(existing.getDecision() != null ? existing.getDecision().getDecision() : null)
                .build();
    }

    private ScopeItemDeltaItem buildCommonDeltaItem(SarmScopeItem sarmItem, ScopeItem existing) {
        return ScopeItemDeltaItem.builder()
                .sourceId(sarmItem.getId())
                .subjectLabel(sarmItem.getSubjectLabel())
                .subjectId(sarmItem.getSubjectId())
                .resourceLabel(sarmItem.getResourceLabel())
                .resourceId(sarmItem.getResourceId())
                .certifierHint(sarmItem.getCertifierHint())
                .localStatus(existing.getStatus())
                .localDecision(existing.getDecision() != null ? existing.getDecision().getDecision() : null)
                .sourceContextData(sarmItem.getContextData())
                .sourceDecisionOptions(sarmItem.getDecisionOptions())
                .build();
    }

    private String formatMap(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return "(empty)";
        return map.toString();
    }

    /**
     * Apply a ScopeItemDelta to the database: add new items, remove deleted items, update changed items.
     *
     * @param campaignId the campaign to sync
     * @param delta      the delta to apply
     * @return a summary of what was applied
     */
    @Transactional
    public ScopeItemDelta applyScopeItemDelta(UUID campaignId, ScopeItemDelta delta) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", campaignId.toString()));

        int[] added = {0};
        int[] removed = {0};
        int[] updated = {0};

        // Add new items
        for (ScopeItemDeltaItem newItem : delta.getNewItems()) {
            // The delta carries no wire item, so callers follow this with confirmScopeItems.
            log.debug("New item {} is inserted by confirmScopeItems", newItem.getSourceId());
            added[0]++;
        }

        // Soft-delete removed items (these have no local decision history).
        for (ScopeItemDeltaItem removedItem : delta.getRemovedItems()) {
            Optional<ScopeItem> toRemove = scopeItemRepository.findLiveBySourceId(campaignId, removedItem.getSourceId());
            toRemove.ifPresent(item -> {
                item.softDelete();
                scopeItemRepository.save(item);
                removed[0]++;
            });
        }

        // Retained items: no longer reported by the source but kept for their decision
        // history. Silently flag reportedLastSync=false — no soft-delete, no user-facing change.
        for (ScopeItemDeltaItem retainedItem : delta.getRetainedItems()) {
            Optional<ScopeItem> toRetain = scopeItemRepository.findLiveBySourceId(campaignId, retainedItem.getSourceId());
            toRetain.ifPresent(item -> {
                if (Boolean.TRUE.equals(item.getReportedLastSync())) {
                    item.setReportedLastSync(false);
                    scopeItemRepository.save(item);
                }
            });
        }

        // Update changed items
        for (ScopeItemDeltaItem changedItem : delta.getChangedItems()) {
            Optional<ScopeItem> toUpdate = scopeItemRepository.findLiveBySourceId(campaignId, changedItem.getSourceId());
            toUpdate.ifPresent(item -> {
                // Update fields that changed
                if (changedItem.getFieldChanges() != null) {
                    if (changedItem.getFieldChanges().containsKey("subjectLabel")) {
                        item.setSubjectLabel(changedItem.getFieldChanges().get("subjectLabel").getNewValue().toString());
                    }
                    if (changedItem.getFieldChanges().containsKey("resourceLabel")) {
                        item.setResourceLabel(changedItem.getFieldChanges().get("resourceLabel").getNewValue().toString());
                    }
                    if (changedItem.getFieldChanges().containsKey("certifierHint")) {
                        String hint = changedItem.getFieldChanges().get("certifierHint").getNewValue().toString();
                        if (Objects.equals(item.getAssignedCertifierId(), item.getCertifierHint())) {
                            item.setAssignedCertifierId(hint);
                        }
                        item.setCertifierHint(hint);
                    }
                    if (changedItem.getFieldChanges().containsKey("contextData")) {
                        // Re-fetch context from source — for now, just log
                        log.info("Context data change detected for item {}", item.getSourceId());
                    }
                    // Reset due date for undecided items
                    if (!item.isDecided()) {
                        item.setDueDate(java.time.Instant.now().plusSeconds(7 * 86400L));
                    }
                }
                // Source-of-truth re-open (§4): the SS still lists this item, so it is
                // still outstanding. Invalidate a stale local decision (unless an async
                // remediation is still awaiting confirmation, §5.4). Decision history is
                // preserved — only the current-decision pointer and workflow state reset.
                if (item.isDecided() && !hasOpenAsyncDispatch(item)) {
                    item.setDecision(null);
                    item.setStatus("pending");
                    item.setReminderCount(0);
                    item.setDueDate(java.time.Instant.now().plusSeconds(7 * 86400L));
                }
                // The SS still lists this item, so it was reported in this sync.
                item.setReportedLastSync(true);
                scopeItemRepository.save(item);
                updated[0]++;
            });
        }

        log.info("Applied delta for campaign {}: {} added, {} removed, {} updated",
                campaignId, added[0], removed[0], updated[0]);
        return delta;
    }

    // ==================== Email Connector CRUD ====================

    @Transactional
    public EmailConnector registerEmailConnector(EmailConnectorCreateRequest request) {
        if (connectorRepository.findByNameAndDeletedAtIsNull(request.getName()).isPresent()) {
            throw new IllegalArgumentException("Connector with name '" + request.getName() + "' already exists.");
        }
        EmailConnector connector = EmailConnector.builder()
                .name(request.getName())
                .description(request.getDescription())
                .smtpHost(request.getSmtpHost())
                .smtpPort(request.getSmtpPort() != null ? request.getSmtpPort() : 587)
                .smtpTls(request.getSmtpTls() != null ? request.getSmtpTls() : true)
                .fromAddress(request.getFromAddress())
                .fromName(request.getFromName())
                .username(request.getUsername())
                .passwordEncrypted(request.getPasswordEncrypted())
                .status(Connector.Status.valueOf(request.getStatus() != null ? request.getStatus() : "ACTIVE"))
                .build();
        connector = emailConnectorRepository.save(connector);
        log.info("Registered email connector: {}", connector.getName());
        return connector;
    }

    @Transactional
    public EmailConnector updateEmailConnector(UUID id, EmailConnectorCreateRequest request) {
        EmailConnector connector = getEmailConnector(id);
        connector.setName(request.getName());
        connector.setDescription(request.getDescription());
        connector.setSmtpHost(request.getSmtpHost());
        if (request.getSmtpPort() != null) connector.setSmtpPort(request.getSmtpPort());
        // An unchecked box arrives as null, so null means "off" here, not "unchanged".
        connector.setSmtpTls(Boolean.TRUE.equals(request.getSmtpTls()));
        connector.setFromAddress(request.getFromAddress());
        connector.setFromName(request.getFromName());
        connector.setUsername(request.getUsername());
        // The stored password is never sent to the browser, so a blank field means "keep it".
        if (hasText(request.getPasswordEncrypted())) connector.setPasswordEncrypted(request.getPasswordEncrypted());
        if (request.getStatus() != null) connector.setStatus(Connector.Status.valueOf(request.getStatus()));
        connector = emailConnectorRepository.save(connector);
        log.info("Updated email connector: {}", connector.getName());
        return connector;
    }

    @Transactional
    public EmailConnector softDeleteEmailConnector(UUID id) {
        EmailConnector connector = getEmailConnector(id);
        connector.softDelete();
        connector = emailConnectorRepository.save(connector);
        log.info("Soft deleted email connector: {}", connector.getName());
        return connector;
    }

    @Transactional(readOnly = true)
    public EmailConnector getEmailConnector(UUID id) {
        return emailConnectorRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("Email Connector", id.toString()));
    }

    @Transactional(readOnly = true)
    public List<EmailConnector> listEmailConnectors() {
        return emailConnectorRepository.findByActiveTrueAndDeletedAtIsNull();
    }

    @Transactional(noRollbackFor = ConnectorTestException.class)
    public EmailConnector testEmailConnector(UUID id) {
        EmailConnector connector = getEmailConnector(id);
        recordTest(connector, () -> ConnectivityProbe.smtp(connector.getSmtpHost(), connector.getSmtpPort()));
        return emailConnectorRepository.save(connector);
    }

    // ==================== Certifier Source Connector CRUD ====================

    @Transactional
    public CertifierSourceConnector registerCertifierSourceConnector(CertifierSourceConnectorCreateRequest request) {
        if (connectorRepository.findByNameAndDeletedAtIsNull(request.getName()).isPresent()) {
            throw new IllegalArgumentException("Connector with name '" + request.getName() + "' already exists.");
        }
        CertifierSourceConnector connector = CertifierSourceConnector.builder()
                .name(request.getName())
                .description(request.getDescription())
                .subType(request.getSubType())
                .connectionUrl(request.getConnectionUrl())
                .bindDn(request.getBindDn())
                .userSearchBase(request.getUserSearchBase())
                .userIdAttribute(request.getUserIdAttribute() != null ? request.getUserIdAttribute() : "eppn")
                .credentialsJson(normalizeJsonMap(request.getCredentialsJson()))
                .status(Connector.Status.valueOf(request.getStatus() != null ? request.getStatus() : "ACTIVE"))
                .build();
        connector = certifierSourceRepository.save(connector);
        log.info("Registered certifier source connector: {} (subtype: {})", connector.getName(), connector.getSubType());
        return connector;
    }

    @Transactional
    public CertifierSourceConnector updateCertifierSourceConnector(UUID id, CertifierSourceConnectorCreateRequest request) {
        CertifierSourceConnector connector = getCertifierSourceConnector(id);
        connector.setName(request.getName());
        connector.setDescription(request.getDescription());
        if (request.getSubType() != null) connector.setSubType(request.getSubType());
        connector.setConnectionUrl(request.getConnectionUrl());
        connector.setBindDn(request.getBindDn());
        connector.setUserSearchBase(request.getUserSearchBase());
        if (request.getUserIdAttribute() != null) connector.setUserIdAttribute(request.getUserIdAttribute());
        if (request.getCredentialsJson() != null) {
            connector.setCredentialsJson(normalizeJsonMap(request.getCredentialsJson()));
        }
        if (request.getStatus() != null) connector.setStatus(Connector.Status.valueOf(request.getStatus()));
        connector = certifierSourceRepository.save(connector);
        log.info("Updated certifier source connector: {}", connector.getName());
        return connector;
    }

    @Transactional
    public CertifierSourceConnector softDeleteCertifierSourceConnector(UUID id) {
        CertifierSourceConnector connector = getCertifierSourceConnector(id);
        connector.softDelete();
        connector = certifierSourceRepository.save(connector);
        log.info("Soft deleted certifier source connector: {}", connector.getName());
        return connector;
    }

    @Transactional(readOnly = true)
    public CertifierSourceConnector getCertifierSourceConnector(UUID id) {
        return certifierSourceRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("Certifier Source Connector", id.toString()));
    }

    @Transactional(readOnly = true)
    public List<CertifierSourceConnector> listCertifierSourceConnectors() {
        return certifierSourceRepository.findByActiveTrueAndDeletedAtIsNull();
    }

    @Transactional(noRollbackFor = ConnectorTestException.class)
    public CertifierSourceConnector testCertifierSourceConnector(UUID id) {
        CertifierSourceConnector connector = getCertifierSourceConnector(id);
        recordTest(connector, () -> ConnectivityProbe.endpoint(connector.getConnectionUrl()));
        return certifierSourceRepository.save(connector);
    }

    // ==================== Auth Source Connector CRUD ====================

    @Transactional
    public AuthSourceConnector registerAuthSourceConnector(AuthSourceConnectorCreateRequest request) {
        if (connectorRepository.findByNameAndDeletedAtIsNull(request.getName()).isPresent()) {
            throw new IllegalArgumentException("Connector with name '" + request.getName() + "' already exists.");
        }
        AuthSourceConnector connector = AuthSourceConnector.builder()
                .name(request.getName())
                .description(request.getDescription())
                .subType(request.getSubType())
                .providerName(request.getProviderName())
                .metadataUrl(request.getMetadataUrl())
                .metadataXml(request.getMetadataXml())
                .discoveryUrl(request.getDiscoveryUrl())
                .clientId(request.getClientId())
                .clientSecretEncrypted(request.getClientSecretEncrypted())
                .callbackUrl(request.getCallbackUrl())
                .issuer(request.getIssuer())
                .scopes(request.getScopes())
                .status(Connector.Status.valueOf(request.getStatus() != null ? request.getStatus() : "ACTIVE"))
                .build();
        applySsoSettings(connector, request);
        requireUsableAuthSource(connector);
        connector = authSourceRepository.save(connector);
        log.info("Registered auth source connector: {} (subtype: {})", connector.getName(), connector.getSubType());
        return connector;
    }

    @Transactional
    public AuthSourceConnector updateAuthSourceConnector(UUID id, AuthSourceConnectorCreateRequest request) {
        AuthSourceConnector connector = getAuthSourceConnector(id);
        connector.setName(request.getName());
        connector.setDescription(request.getDescription());
        if (request.getSubType() != null) connector.setSubType(request.getSubType());
        connector.setProviderName(request.getProviderName());
        connector.setMetadataUrl(request.getMetadataUrl());
        connector.setMetadataXml(request.getMetadataXml());
        connector.setDiscoveryUrl(request.getDiscoveryUrl());
        connector.setClientId(request.getClientId());
        // The stored secret is never sent to the browser, so a blank field means "keep it".
        if (hasText(request.getClientSecretEncrypted())) {
            connector.setClientSecretEncrypted(request.getClientSecretEncrypted());
        }
        connector.setCallbackUrl(request.getCallbackUrl());
        connector.setIssuer(request.getIssuer());
        connector.setScopes(request.getScopes());
        if (request.getStatus() != null) connector.setStatus(Connector.Status.valueOf(request.getStatus()));
        applySsoSettings(connector, request);
        requireUsableAuthSource(connector);
        connector = authSourceRepository.save(connector);
        log.info("Updated auth source connector: {}", connector.getName());
        return connector;
    }

    /** Copy the form's user-mapping fields into the connector's config JSON. */
    private void applySsoSettings(AuthSourceConnector connector, AuthSourceConnectorCreateRequest request) {
        Map<String, Object> config = new HashMap<>(connector.getConfig() != null ? connector.getConfig() : Map.of());
        config.put(SsoSettings.USERNAME_ATTRIBUTE, trimmed(request.getUsernameAttribute()));
        config.put(SsoSettings.EMAIL_ATTRIBUTE, trimmed(request.getEmailAttribute()));
        config.put(SsoSettings.DISPLAY_NAME_ATTRIBUTE, trimmed(request.getDisplayNameAttribute()));
        config.put(SsoSettings.ROLES_ATTRIBUTE, trimmed(request.getRolesAttribute()));
        config.put(SsoSettings.ROLE_MAPPING, SsoSettings.parseRoleMapping(request.getRoleMapping()));
        List<String> defaults = request.getDefaultRoles() != null ? request.getDefaultRoles() : List.of();
        defaults.forEach(edu.virginia.arms.entity.enums.UserRole::valueOf); // rejects an unknown role
        config.put(SsoSettings.DEFAULT_ROLES, new ArrayList<>(defaults));
        config.put(SsoSettings.AUTO_PROVISION, !Boolean.FALSE.equals(request.getAutoProvision()));
        config.put(SsoSettings.SARM_IDENTIFIER_ATTRIBUTE, trimmed(request.getSarmIdentifierAttribute()));
        config.put(SsoSettings.SARM_IDENTIFIER_TEMPLATE, trimmed(request.getSarmIdentifierTemplate()));
        connector.setConfig(config);
    }

    /** Say at save time what would otherwise only fail when someone tries to sign in. */
    private void requireUsableAuthSource(AuthSourceConnector connector) {
        if (SsoRegistrations.isOidc(connector)) {
            if (!hasText(connector.getIssuer()) && !hasText(connector.getDiscoveryUrl())) {
                throw new IllegalArgumentException("An OIDC provider needs an issuer or a discovery URL.");
            }
            if (!hasText(connector.getClientId())) {
                throw new IllegalArgumentException("An OIDC provider needs a client ID.");
            }
        } else if (SsoRegistrations.isSaml(connector)) {
            if (!hasText(connector.getMetadataUrl()) && !hasText(connector.getMetadataXml())) {
                throw new IllegalArgumentException("A SAML provider needs a metadata URL or metadata XML.");
            }
        } else {
            throw new IllegalArgumentException("Type must be OIDC or SAML2.");
        }
    }

    /** The edit form's view of an auth source. The client secret is never sent back. */
    @Transactional(readOnly = true)
    public AuthSourceConnectorCreateRequest authSourceForm(UUID id) {
        AuthSourceConnector connector = getAuthSourceConnector(id);
        SsoSettings settings = SsoSettings.of(connector);
        AuthSourceConnectorCreateRequest form = new AuthSourceConnectorCreateRequest();
        form.setName(connector.getName());
        form.setDescription(connector.getDescription());
        form.setSubType(SsoRegistrations.isSaml(connector) ? "SAML2" : "OIDC");
        form.setProviderName(connector.getProviderName());
        form.setMetadataUrl(connector.getMetadataUrl());
        form.setMetadataXml(connector.getMetadataXml());
        form.setDiscoveryUrl(connector.getDiscoveryUrl());
        form.setClientId(connector.getClientId());
        form.setIssuer(connector.getIssuer());
        form.setScopes(connector.getScopes());
        form.setStatus(connector.getStatus().name());
        form.setUsernameAttribute(settings.usernameAttribute());
        form.setEmailAttribute(settings.emailAttribute());
        form.setDisplayNameAttribute(settings.displayNameAttribute());
        form.setRolesAttribute(settings.rolesAttribute());
        form.setRoleMapping(SsoSettings.formatRoleMapping(
                connector.getConfig() != null ? connector.getConfig().get(SsoSettings.ROLE_MAPPING) : null));
        form.setDefaultRoles(new ArrayList<>(settings.defaultRoles().stream().map(Enum::name).toList()));
        form.setAutoProvision(settings.autoProvision());
        form.setSarmIdentifierAttribute(settings.sarmIdentifierAttribute());
        form.setSarmIdentifierTemplate(settings.sarmIdentifierTemplate());
        return form;
    }

    /** The edit form's view of an email connector. The password is never sent back. */
    @Transactional(readOnly = true)
    public EmailConnectorCreateRequest emailForm(UUID id) {
        EmailConnector connector = getEmailConnector(id);
        EmailConnectorCreateRequest form = new EmailConnectorCreateRequest();
        form.setName(connector.getName());
        form.setDescription(connector.getDescription());
        form.setSmtpHost(connector.getSmtpHost());
        form.setSmtpPort(connector.getSmtpPort());
        form.setSmtpTls(connector.getSmtpTls());
        form.setFromAddress(connector.getFromAddress());
        form.setFromName(connector.getFromName());
        form.setUsername(connector.getUsername());
        form.setStatus(connector.getStatus().name());
        return form;
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }

    @Transactional
    public AuthSourceConnector softDeleteAuthSourceConnector(UUID id) {
        AuthSourceConnector connector = getAuthSourceConnector(id);
        connector.softDelete();
        connector = authSourceRepository.save(connector);
        log.info("Soft deleted auth source connector: {}", connector.getName());
        return connector;
    }

    @Transactional(readOnly = true)
    public AuthSourceConnector getAuthSourceConnector(UUID id) {
        return authSourceRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("Auth Source Connector", id.toString()));
    }

    @Transactional(readOnly = true)
    public List<AuthSourceConnector> listAuthSourceConnectors() {
        return authSourceRepository.findByActiveTrueAndDeletedAtIsNull();
    }

    @Transactional(noRollbackFor = ConnectorTestException.class)
    public AuthSourceConnector testAuthSourceConnector(UUID id) {
        AuthSourceConnector connector = getAuthSourceConnector(id);
        recordTest(connector, () -> {
            String url = hasText(connector.getMetadataUrl()) ? connector.getMetadataUrl() : connector.getDiscoveryUrl();
            if (!hasText(url)) {
                throw new ConnectorTestException(
                        "Nothing to test: this connector has no metadata URL or discovery URL.");
            }
            ConnectivityProbe.httpGet(url);
        });
        return authSourceRepository.save(connector);
    }

    /**
     * Run a reachability check and record its outcome on the connector. A failure is saved
     * too (callers use noRollbackFor) and then rethrown. "reachable" is deliberate: the
     * check does not log in, so it does not vouch for the credentials.
     */
    private void recordTest(Connector connector, Runnable check) {
        connector.setLastSyncAt(Instant.now());
        try {
            check.run();
            connector.setLastSyncStatus("reachable");
        } catch (ConnectorTestException e) {
            String status = "test_failed: " + e.getMessage();
            connector.setLastSyncStatus(status.length() > 255 ? status.substring(0, 255) : status);
            connectorRepository.save(connector);
            log.warn("Connector {} failed its test: {}", connector.getName(), e.getMessage());
            throw e;
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    // ==================== Unified List ====================

    /**
     * Gets a single connector by ID, across all types.
     * Returns a ConnectorResponse for display in edit forms.
     */
    @Transactional(readOnly = true)
    public ConnectorResponse getConnectorById(UUID id) {
        Connector connector = connectorRepository.findById(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("Connector not found: " + id));
        if (connector instanceof SarmSourceConnector sarm) return toResponseSarm(sarm);
        if (connector instanceof EmailConnector email) return toResponseEmail(email);
        if (connector instanceof CertifierSourceConnector cert) return toResponseCertifier(cert);
        if (connector instanceof AuthSourceConnector auth) return toResponseAuth(auth);
        throw new edu.virginia.arms.exception.ResourceNotFoundException("Unknown connector type: " + connector.getConnectorType());
    }

    /**
     * Lists all active connectors across all types (SARM source, email, certifier source, auth source).
     * Returns a unified list of ConnectorResponse objects for display in a single table.
     */
    @Transactional(readOnly = true)
    public List<ConnectorResponse> listAllConnectors() {
        List<ConnectorResponse> result = new ArrayList<>();
        sarmSourceRepository.findByActiveTrueAndDeletedAtIsNull().forEach(c ->
                result.add(toResponseSarm(c)));
        emailConnectorRepository.findByActiveTrueAndDeletedAtIsNull().forEach(c ->
                result.add(toResponseEmail(c)));
        certifierSourceRepository.findByActiveTrueAndDeletedAtIsNull().forEach(c ->
                result.add(toResponseCertifier(c)));
        authSourceRepository.findByActiveTrueAndDeletedAtIsNull().forEach(c ->
                result.add(toResponseAuth(c)));
        return result;
    }

    private ConnectorResponse toResponseSarm(SarmSourceConnector c) {
        String authMethod = normalizeAuthMethod(c.getAuthMethod());
        return ConnectorResponse.builder()
                .id(c.getId())
                .name(c.getName())
                .description(c.getDescription())
                .connectorType("SARM_SOURCE")
                .displayType("SARM Source")
                .status(c.getStatus().name())
                .detailField1(c.getBaseUrl())
                .detailField2(authMethod)
                .authMethod(authMethod)
                .active(c.isActive())
                .createdAt(c.getCreatedAt())
                .build();
    }

    private String normalizeAuthMethod(String raw) {
        if (raw == null) return "BEARER_TOKEN";
        String upper = raw.toUpperCase();
        return switch (upper) {
            case "BEARER", "BEARER_TOKEN" -> "BEARER_TOKEN";
            case "OAUTH2", "OAUTH_2", "OAUTH_2.0" -> "OAUTH2";
            case "API_KEY", "APIKEY" -> "API_KEY";
            case "BASIC", "BASIC_AUTH" -> "BASIC_AUTH";
            default -> "BEARER_TOKEN";
        };
    }

    private ConnectorResponse toResponseEmail(EmailConnector c) {
        String detail1 = c.getSmtpHost();
        if (c.getSmtpPort() != null) {
            detail1 = detail1 + ":" + c.getSmtpPort();
        }
        return ConnectorResponse.builder()
                .id(c.getId())
                .name(c.getName())
                .description(c.getDescription())
                .connectorType("EMAIL")
                .displayType("Email (SMTP)")
                .status(c.getStatus().name())
                .detailField1(detail1)
                .detailField2(c.getFromAddress())
                .authMethod("N/A")
                .active(c.isActive())
                .createdAt(c.getCreatedAt())
                .build();
    }

    private ConnectorResponse toResponseCertifier(CertifierSourceConnector c) {
        return ConnectorResponse.builder()
                .id(c.getId())
                .name(c.getName())
                .description(c.getDescription())
                .connectorType("CERTIFIER_SOURCE")
                .displayType("Certifier (" + c.getSubType() + ")")
                .status(c.getStatus().name())
                .detailField1(c.getConnectionUrl())
                .detailField2(c.getUserIdAttribute())
                .authMethod("N/A")
                .active(c.isActive())
                .createdAt(c.getCreatedAt())
                .build();
    }

    private ConnectorResponse toResponseAuth(AuthSourceConnector c) {
        String detail1 = c.getMetadataUrl();
        if (detail1 == null) {
            detail1 = c.getDiscoveryUrl();
        }
        return ConnectorResponse.builder()
                .id(c.getId())
                .name(c.getName())
                .description(c.getDescription())
                .connectorType("AUTH_SOURCE")
                .displayType("Auth (" + c.getSubType() + ")")
                .status(c.getStatus().name())
                .detailField1(detail1)
                .detailField2(c.getProviderName())
                .authMethod("N/A")
                .active(c.isActive())
                .createdAt(c.getCreatedAt())
                .build();
    }

    /**
     * Normalize credentials/config into a Map<String, Object>.
     * Accepts either a Map (REST API, deserialized by Jackson) or a String
     * (web form textarea with JSON content) and returns a Map.
     * Returns an empty map for null/blank input.
     */
    private Map<String, Object> normalizeJsonMap(Object value) {
        if (value == null) {
            return new HashMap<>();
        }
        if (value instanceof Map<?, ?> map) {
            // REST API: Jackson already deserialized the JSON object into a Map
            @SuppressWarnings("unchecked")
            Map<String, Object> typed = (Map<String, Object>) map;
            return typed;
        }
        if (value instanceof String str) {
            // Web form: textarea submitted as a JSON string
            if (str.isBlank()) {
                return new HashMap<>();
            }
            try {
                return objectMapper.readValue(str, new TypeReference<Map<String, Object>>() {});
            } catch (Exception e) {
                log.warn("Failed to parse JSON map from string: {}", e.getMessage());
                return new HashMap<>();
            }
        }
        // Fallback: try to parse as JSON string anyway
        try {
            return objectMapper.readValue(value.toString(), new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            log.warn("Failed to parse JSON map (type: {}): {}", value.getClass().getName(), e.getMessage());
            return new HashMap<>();
        }
    }
}

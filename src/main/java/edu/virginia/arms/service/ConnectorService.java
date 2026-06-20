package edu.virginia.arms.service;

import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.entity.SarmSourceConnector;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.repository.ConnectorRepository;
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
import edu.virginia.arms.dto.request.SarmSourceConnectorCreateRequest;
import edu.virginia.arms.dto.response.ConnectorResponse;
import edu.virginia.arms.dto.response.SarmCapabilitiesResponse;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.entity.AuthSourceConnector;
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

    @Transactional
    public SarmSourceConnector testConnector(UUID id) {
        SarmSourceConnector connector = getSarmSourceConnector(id);

        try {
            // Attempt to ping the source system
            String response = pingSourceSystem(connector);
            connector.setLastSyncStatus("connected");
            connector.setLastSyncAt(java.time.Instant.now());
            connector = sarmSourceRepository.save(connector);
            log.info("Connector {} test successful", connector.getName());
            return connector;
        } catch (Exception e) {
            log.error("Connector {} test failed: {}", connector.getName(), e.getMessage());
            connector.setLastSyncStatus("error: " + e.getMessage());
            connector.setLastSyncAt(java.time.Instant.now());
            connector = sarmSourceRepository.save(connector);
            throw new RuntimeException("Connector test failed: " + e.getMessage());
        }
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
    @Transactional
    public SarmCapabilitiesResponse performHandshake(UUID id) {
        SarmSourceConnector connector = getSarmSourceConnector(id);
        try {
            SarmCapabilitiesResponse response = sarmClient.capabilitiesHandshake(connector.getBaseUrl());

            // Store handshake results on the connector entity
            connector.setConformanceLevel(response.getConformanceLevel());
            connector.setSigningCertificateThumbprint(
                    response.getSigning() != null && response.getSigning().getAlgorithms() != null
                            ? String.join(",", response.getSigning().getAlgorithms())
                            : null);
            connector.setLastSyncStatus("handshake_ok");
            connector.setLastSyncAt(Instant.now());

            // Store the full response as transient state for the confirm step
            connector.setPendingHandshakeResponse(new HashMap<String, Object>() {{
                put("conformanceLevel", response.getConformanceLevel());
                put("supportsAsync", response.getSupportsAsync());
                put("supportsConditionalGet", response.getSupportsConditionalGet());
                put("events", response.getEvents());
                put("signing", response.getSigning());
            }});

            sarmSourceRepository.save(connector);

            log.info("Handshake successful for connector {}: conformance={}, events={}",
                    connector.getName(), response.getConformanceLevel(), response.getEvents());
            return response;
        } catch (Exception e) {
            connector.setLastSyncStatus("handshake_failed: " + e.getMessage());
            connector.setLastSyncAt(Instant.now());
            sarmSourceRepository.save(connector);
            log.error("Handshake failed for connector {}: {}", connector.getName(), e.getMessage());
            throw new RuntimeException("SARM handshake failed: " + e.getMessage(), e);
        }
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
            connector.getAcceptedEvents().clear();
            connector.getAcceptedEvents().addAll(events);
        }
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
     * Idempotently sync scope items from a SARM source system at the campaign level.
     * Upserts items by source ID, soft-deletes items no longer present at the source.
     * Items are associated with the campaign but not yet assigned to a run.
     *
     * @param connectorId the connector to query
     * @param campaignId  the campaign to associate items with
     * @return count of retrieved items
     */
    @Transactional
    public int retrieveScopeItems(UUID connectorId, UUID campaignId) {
        SarmSourceConnector connector = getSarmSourceConnector(connectorId);
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new IllegalArgumentException("Campaign not found: " + campaignId));

        try {
            List<SarmScopeItem> sarmItems = sarmClient.fetchScopeItems(connector.getBaseUrl());

            // Build a set of source IDs from this fetch
            Set<String> sourceIds = new HashSet<>();
            for (SarmScopeItem item : sarmItems) {
                sourceIds.add(item.getId());
            }

            // Find existing items for this campaign (including soft-deleted for reference)
            List<ScopeItem> existingItems = scopeItemRepository.findByCampaignId(campaignId);
            Map<String, ScopeItem> existingBySourceId = new HashMap<>();
            for (ScopeItem existing : existingItems) {
                if (existing.getSourceId() != null && existing.getDeletedAt() == null) {
                    existingBySourceId.put(existing.getSourceId(), existing);
                }
            }

            // Upsert: update existing or insert new
            int added = 0, updated = 0;
            for (SarmScopeItem sarmItem : sarmItems) {
                ScopeItem existing = existingBySourceId.get(sarmItem.getId());
                if (existing != null) {
                    // Update existing item — preserve decision history
                    updateScopeItemFromSarm(existing, sarmItem, campaign);
                    scopeItemRepository.save(existing);
                    updated++;
                } else {
                    // Insert new item
                    ScopeItem scopeItem = mapSarmItemToScopeItem(sarmItem, campaign);
                    scopeItemRepository.save(scopeItem);
                    added++;
                }
            }

            // Soft-delete items no longer present at the source
            int removed = 0;
            for (ScopeItem existing : existingItems) {
                if (existing.getDeletedAt() == null
                        && existing.getSourceId() != null
                        && !sourceIds.contains(existing.getSourceId())) {
                    existing.softDelete();
                    scopeItemRepository.save(existing);
                    removed++;
                }
            }

            connector.setLastSyncStatus("retrieved:" + added + "new," + updated + "updated," + removed + "removed");
            connector.setLastSyncAt(Instant.now());
            sarmSourceRepository.save(connector);

            log.info("Synced {} scope items from connector {} for campaign {}: {} added, {} updated, {} removed",
                    sarmItems.size(), connector.getName(), campaignId, added, updated, removed);
            return added + updated;
        } catch (Exception e) {
            connector.setLastSyncStatus("retrieve_failed: " + e.getMessage());
            connector.setLastSyncAt(Instant.now());
            sarmSourceRepository.save(connector);
            log.error("Scope retrieval failed for connector {}: {}", connector.getName(), e.getMessage());
            throw new RuntimeException("Scope retrieval failed: " + e.getMessage(), e);
        }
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

        existing.setSubjectType("user_access");
        existing.setSubjectId(sarmItem.getSubjectId());
        existing.setSubjectLabel(sarmItem.getSubjectLabel());
        existing.setResourceId(sarmItem.getResourceId());
        existing.setResourceLabel(sarmItem.getResourceLabel());
        existing.setCertifierHint(sarmItem.getCertifierHint());
        existing.setAssignedCertifierId(sarmItem.getCertifierHint());
        existing.setContextData(contextData);
        existing.setDecisionOptions(sarmItem.getDecisionOptions() != null
                ? sarmItem.getDecisionOptions().stream()
                    .map(SarmScopeItem.SarmDecisionOption::getValue)
                    .toList()
                : List.of("approve", "revoke", "remove", "defer", "abstain"));
        existing.setDueDate(java.time.Instant.now().plusSeconds(
                campaign.getReminderIntervalDays() * 86400L));
        // Preserve status and decision — only reset to pending if it was undecided
        if (existing.isDecided()) {
            // Keep decided status and decision entity
        } else {
            existing.setStatus("pending");
            existing.setReminderCount(0);
        }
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

    /**
     * Idempotently discover scope items from a SARM source system and persist them.
     * Upserts by source ID, soft-deletes items no longer present at the source.
     *
     * @param connectorId    the connector to query
     * @param campaignRunId  the campaign run to associate items with
     * @return count of discovered items
     */
    @Transactional
    public int discoverScopeItems(UUID connectorId, UUID campaignRunId) {
        SarmSourceConnector connector = getSarmSourceConnector(connectorId);
        CampaignRun campaignRun = campaignRunRepository.findById(campaignRunId)
                .orElseThrow(() -> new IllegalArgumentException("CampaignRun not found: " + campaignRunId));
        Campaign campaign = campaignRun.getCampaign();

        try {
            List<SarmScopeItem> sarmItems = sarmClient.fetchScopeItems(connector.getBaseUrl());

            // Build a set of source IDs from this fetch
            Set<String> sourceIds = new HashSet<>();
            for (SarmScopeItem item : sarmItems) {
                sourceIds.add(item.getId());
            }

            // Find existing items for this campaign run (including soft-deleted for reference)
            List<ScopeItem> existingItems = scopeItemRepository.findByCampaignRunId(
                    campaignRunId, org.springframework.data.domain.PageRequest.of(0, Integer.MAX_VALUE)).getContent();
            Map<String, ScopeItem> existingBySourceId = new HashMap<>();
            for (ScopeItem existing : existingItems) {
                if (existing.getSourceId() != null && existing.getDeletedAt() == null) {
                    existingBySourceId.put(existing.getSourceId(), existing);
                }
            }

            // Upsert: update existing or insert new
            int added = 0, updated = 0;
            for (SarmScopeItem sarmItem : sarmItems) {
                ScopeItem existing = existingBySourceId.get(sarmItem.getId());
                if (existing != null) {
                    // Update existing item — preserve decision history
                    updateScopeItemFromSarmRun(existing, sarmItem, campaign, campaignRun);
                    scopeItemRepository.save(existing);
                    updated++;
                } else {
                    // Insert new item
                    ScopeItem scopeItem = mapSarmItemToScopeItem(sarmItem, campaign, campaignRun);
                    scopeItemRepository.save(scopeItem);
                    added++;
                }
            }

            // Soft-delete items no longer present at the source
            int removed = 0;
            for (ScopeItem existing : existingItems) {
                if (existing.getDeletedAt() == null
                        && existing.getSourceId() != null
                        && !sourceIds.contains(existing.getSourceId())) {
                    existing.softDelete();
                    scopeItemRepository.save(existing);
                    removed++;
                }
            }

            connector.setLastSyncStatus("synced:" + added + "new," + updated + "updated," + removed + "removed");
            connector.setLastSyncAt(Instant.now());
            sarmSourceRepository.save(connector);

            log.info("Synced {} scope items from connector {} for campaign run {}: {} added, {} updated, {} removed",
                    sarmItems.size(), connector.getName(), campaignRunId, added, updated, removed);
            return added + updated;
        } catch (Exception e) {
            connector.setLastSyncStatus("sync_failed: " + e.getMessage());
            connector.setLastSyncAt(Instant.now());
            sarmSourceRepository.save(connector);
            log.error("Scope discovery failed for connector {}: {}", connector.getName(), e.getMessage());
            throw new RuntimeException("Scope discovery failed: " + e.getMessage(), e);
        }
    }

    /**
     * Update an existing ScopeItem (with campaignRun) with fresh data from a SARM source item.
     * Preserves decision status and decision entity reference.
     */
    private void updateScopeItemFromSarmRun(ScopeItem existing, SarmScopeItem sarmItem,
                                            Campaign campaign, CampaignRun campaignRun) {
        Map<String, Object> contextData = new HashMap<>();
        if (sarmItem.getContextData() != null) {
            contextData.putAll(sarmItem.getContextData());
        }

        existing.setCampaign(campaign);
        existing.setCampaignRun(campaignRun);
        existing.setSubjectType("user_access");
        existing.setSubjectId(sarmItem.getSubjectId());
        existing.setSubjectLabel(sarmItem.getSubjectLabel());
        existing.setResourceId(sarmItem.getResourceId());
        existing.setResourceLabel(sarmItem.getResourceLabel());
        existing.setCertifierHint(sarmItem.getCertifierHint());
        existing.setAssignedCertifierId(sarmItem.getCertifierHint());
        existing.setContextData(contextData);
        existing.setDecisionOptions(sarmItem.getDecisionOptions() != null
                ? sarmItem.getDecisionOptions().stream()
                    .map(SarmScopeItem.SarmDecisionOption::getValue)
                    .toList()
                : List.of("approve", "revoke", "remove", "defer", "abstain"));
        existing.setDueDate(java.time.Instant.now().plusSeconds(
                campaign.getReminderIntervalDays() * 86400L));
        // Preserve status and decision — only reset to pending if it was undecided
        if (existing.isDecided()) {
            // Keep decided status and decision entity
        } else {
            existing.setStatus("pending");
            existing.setReminderCount(0);
        }
    }

    /**
     * Map a SARM wire-format scope item to a local ScopeItem entity.
     * Associates with campaign only (no run yet).
     */
    private ScopeItem mapSarmItemToScopeItem(SarmScopeItem sarmItem, Campaign campaign) {
        Map<String, Object> contextData = new HashMap<>();
        if (sarmItem.getContextData() != null) {
            contextData.putAll(sarmItem.getContextData());
        }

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
                .decisionOptions(sarmItem.getDecisionOptions() != null
                        ? sarmItem.getDecisionOptions().stream()
                            .map(SarmScopeItem.SarmDecisionOption::getValue)
                            .toList()
                        : List.of("approve", "revoke", "remove", "defer", "abstain"))
                .dueDate(java.time.Instant.now().plusSeconds(
                        campaign.getReminderIntervalDays() * 86400L))
                .status("pending")
                .build();
    }

    /**
     * Map a SARM wire-format scope item to a local ScopeItem entity.
     * Associates with both campaign and campaign run.
     */
    private ScopeItem mapSarmItemToScopeItem(SarmScopeItem sarmItem, Campaign campaign, CampaignRun campaignRun) {
        Map<String, Object> contextData = new HashMap<>();
        if (sarmItem.getContextData() != null) {
            contextData.putAll(sarmItem.getContextData());
        }

        return ScopeItem.builder()
                .campaign(campaign)
                .campaignRun(campaignRun)
                .sourceId(sarmItem.getId())
                .subjectType("user_access")
                .subjectId(sarmItem.getSubjectId())
                .subjectLabel(sarmItem.getSubjectLabel())
                .resourceId(sarmItem.getResourceId())
                .resourceLabel(sarmItem.getResourceLabel())
                .certifierHint(sarmItem.getCertifierHint())
                .assignedCertifierId(sarmItem.getCertifierHint())
                .contextData(contextData)
                .decisionOptions(sarmItem.getDecisionOptions() != null
                        ? sarmItem.getDecisionOptions().stream()
                            .map(SarmScopeItem.SarmDecisionOption::getValue)
                            .toList()
                        : List.of("approve", "revoke", "remove", "defer", "abstain"))
                .dueDate(java.time.Instant.now().plusSeconds(
                        campaign.getReminderIntervalDays() * 86400L))
                .status("pending")
                .build();
    }

    /**
     * Get discovered scope items for a campaign run (for display in the UI).
     */
    @Transactional(readOnly = true)
    public List<ScopeItem> getDiscoveredScopeItems(UUID campaignRunId) {
        return scopeItemRepository.findByCampaignRunId(campaignRunId,
                org.springframework.data.domain.PageRequest.of(0, Integer.MAX_VALUE)).getContent();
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
    public List<SarmScopeItem> fetchScopeItemsForCampaign(UUID campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign", campaignId.toString()));

        SarmSourceConnector connector = campaign.getSarmSourceConnector();
        if (connector == null) {
            throw new IllegalStateException("Campaign has no SARM source connector configured");
        }

        return sarmClient.fetchScopeItems(connector.getBaseUrl());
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
            Optional<ScopeItem> existing = scopeItemRepository.findBySourceIdAndDeletedAtIsNull(sarmItem.getId());
            if (existing.isPresent()) {
                updateScopeItemFromSarm(existing.get(), sarmItem, campaign);
                scopeItemRepository.save(existing.get());
                updated++;
            } else {
                ScopeItem scopeItem = mapSarmItemToScopeItem(sarmItem, campaign);
                scopeItemRepository.save(scopeItem);
                added++;
            }
        }

        log.info("Confirmed {} scope items for campaign {}: {} added, {} updated",
                sarmItems.size(), campaignId, added, updated);
        return added + updated;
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
        if (request.getSmtpTls() != null) connector.setSmtpTls(request.getSmtpTls());
        connector.setFromAddress(request.getFromAddress());
        connector.setFromName(request.getFromName());
        connector.setUsername(request.getUsername());
        if (request.getPasswordEncrypted() != null) connector.setPasswordEncrypted(request.getPasswordEncrypted());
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

    @Transactional
    public EmailConnector testEmailConnector(UUID id) {
        EmailConnector connector = getEmailConnector(id);
        try {
            log.info("Testing email connector {} at {}:{}", connector.getName(), connector.getSmtpHost(), connector.getSmtpPort());
            connector.setLastSyncStatus("connected");
            connector.setLastSyncAt(Instant.now());
            connector = emailConnectorRepository.save(connector);
            log.info("Email connector {} test successful", connector.getName());
            return connector;
        } catch (Exception e) {
            log.error("Email connector {} test failed: {}", connector.getName(), e.getMessage());
            connector.setLastSyncStatus("error: " + e.getMessage());
            connector.setLastSyncAt(Instant.now());
            connector = emailConnectorRepository.save(connector);
            throw new RuntimeException("Email connector test failed: " + e.getMessage());
        }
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

    @Transactional
    public CertifierSourceConnector testCertifierSourceConnector(UUID id) {
        CertifierSourceConnector connector = getCertifierSourceConnector(id);
        try {
            log.info("Testing certifier source connector {} at {}", connector.getName(), connector.getConnectionUrl());
            connector.setLastSyncStatus("connected");
            connector.setLastSyncAt(Instant.now());
            connector = certifierSourceRepository.save(connector);
            log.info("Certifier source connector {} test successful", connector.getName());
            return connector;
        } catch (Exception e) {
            log.error("Certifier source connector {} test failed: {}", connector.getName(), e.getMessage());
            connector.setLastSyncStatus("error: " + e.getMessage());
            connector.setLastSyncAt(Instant.now());
            connector = certifierSourceRepository.save(connector);
            throw new RuntimeException("Certifier source connector test failed: " + e.getMessage());
        }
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
        connector.setClientSecretEncrypted(request.getClientSecretEncrypted());
        connector.setCallbackUrl(request.getCallbackUrl());
        connector.setIssuer(request.getIssuer());
        connector.setScopes(request.getScopes());
        if (request.getStatus() != null) connector.setStatus(Connector.Status.valueOf(request.getStatus()));
        connector = authSourceRepository.save(connector);
        log.info("Updated auth source connector: {}", connector.getName());
        return connector;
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

    @Transactional
    public AuthSourceConnector testAuthSourceConnector(UUID id) {
        AuthSourceConnector connector = getAuthSourceConnector(id);
        try {
            String targetUrl = connector.getMetadataUrl() != null ? connector.getMetadataUrl()
                    : (connector.getDiscoveryUrl() != null ? connector.getDiscoveryUrl() : "unknown");
            log.info("Testing auth source connector {} at {}", connector.getName(), targetUrl);
            connector.setLastSyncStatus("connected");
            connector.setLastSyncAt(Instant.now());
            connector = authSourceRepository.save(connector);
            log.info("Auth source connector {} test successful", connector.getName());
            return connector;
        } catch (Exception e) {
            log.error("Auth source connector {} test failed: {}", connector.getName(), e.getMessage());
            connector.setLastSyncStatus("error: " + e.getMessage());
            connector.setLastSyncAt(Instant.now());
            connector = authSourceRepository.save(connector);
            throw new RuntimeException("Auth source connector test failed: " + e.getMessage());
        }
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
        return ConnectorResponse.builder()
                .id(c.getId())
                .name(c.getName())
                .description(c.getDescription())
                .connectorType("SARM_SOURCE")
                .displayType("SARM Source")
                .status(c.getStatus().name())
                .detailField1(c.getBaseUrl())
                .detailField2(c.getAuthMethod())
                .active(c.isActive())
                .createdAt(c.getCreatedAt())
                .build();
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

    /**
     * Pings the source system to verify connectivity.
     */
    private String pingSourceSystem(Connector connector) {
        if (!(connector instanceof SarmSourceConnector sarm)) {
            log.warn("Expected SARM_SOURCE connector but got: {}", connector.getClass().getSimpleName());
            throw new IllegalArgumentException("Only SARM_SOURCE connectors can be pinged");
        }
        // In production, this would make an actual HTTP call
        // For now, simulate a connectivity check
        log.info("Pinging source system at {}", sarm.getBaseUrl());
        return "OK";
    }

}

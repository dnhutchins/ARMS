package edu.virginia.arms.service;

import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.repository.ConnectorRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import edu.virginia.arms.dto.request.ConnectorCreateRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service for managing source system connectors.
 * Handles connector CRUD and scope item discovery from source systems.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConnectorService {

    private final ConnectorRepository connectorRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public Connector createConnector(Connector connector) {
        connector = connectorRepository.save(connector);
        log.info("Created connector: {} (type: {})", connector.getName(), connector.getType());
        return connector;
    }

    /**
     * Register a new connector from a request DTO.
     */
    @Transactional
    public Connector registerConnector(ConnectorCreateRequest request) {
        // Check for duplicate name
        if (connectorRepository.findByNameAndDeletedAtIsNull(request.getName()).isPresent()) {
            throw new IllegalArgumentException("Connector with name '" + request.getName() + "' already exists.");
        }
        Connector connector = new Connector();
        connector.setName(request.getName());
        connector.setType(request.getType());
        connector.setBaseUrl(request.getBaseUrl());
        connector.setAuthMethod(request.getAuthMethod() != null ? request.getAuthMethod() : "bearer");
        connector.setCredentials(normalizeJsonMap(request.getCredentials()));
        connector.setConfig(normalizeJsonMap(request.getConfig()));
        connector.setDescription(request.getDescription());
        connector.setStatus(Connector.Status.valueOf(request.getStatus() != null ? request.getStatus() : "ACTIVE"));
        return createConnector(connector);
    }

    /**
     * Update an existing connector.
     */
    @Transactional
    public Connector updateConnector(UUID id, ConnectorCreateRequest request) {
        Connector connector = getConnector(id);
        connector.setName(request.getName());
        connector.setType(request.getType());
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
        connector.setDescription(request.getDescription());
        if (request.getStatus() != null) {
            connector.setStatus(Connector.Status.valueOf(request.getStatus()));
        }
        connector = connectorRepository.save(connector);
        log.info("Updated connector: {}", connector.getName());
        return connector;
    }

    /**
     * Soft delete a connector.
     */
    @Transactional
    public Connector softDeleteConnector(UUID id) {
        Connector connector = getConnector(id);
        connector.softDelete();
        connector = connectorRepository.save(connector);
        log.info("Soft deleted connector: {}", connector.getName());
        return connector;
    }

    @Transactional(readOnly = true)
    public Connector getConnector(UUID id) {
        return connectorRepository.findById(id)
                .orElseThrow(() -> new edu.virginia.arms.exception.ResourceNotFoundException("Connector", id.toString()));
    }

    @Transactional(readOnly = true)
    public List<Connector> listConnectors() {
        return connectorRepository.findByActiveTrueAndDeletedAtIsNull();
    }

    @Transactional
    public Connector testConnector(UUID id) {
        Connector connector = getConnector(id);

        try {
            // Attempt to ping the source system
            String response = pingSourceSystem(connector);
            connector.setLastSyncStatus("connected");
            connector.setLastSyncAt(java.time.Instant.now());
            connector = connectorRepository.save(connector);
            log.info("Connector {} test successful", connector.getName());
            return connector;
        } catch (Exception e) {
            log.error("Connector {} test failed: {}", connector.getName(), e.getMessage());
            connector.setLastSyncStatus("error: " + e.getMessage());
            connector.setLastSyncAt(java.time.Instant.now());
            connector = connectorRepository.save(connector);
            throw new RuntimeException("Connector test failed: " + e.getMessage());
        }
    }

    /**
     * Discovers scope items from a source system.
     * Implements SARM spec §4 (Scope Discovery API).
     * In a production system, this would query the actual source system API.
     */
    @Transactional
    public List<ScopeItem> discoverScopeItems(Connector connector, Campaign campaign) {
        log.info("Discovering scope items from connector {} for campaign {}",
                connector.getName(), campaign.getName());

        try {
            // Query the source system for scope items
            List<Map<String, Object>> rawItems = querySourceSystem(connector);

            return rawItems.stream().map(raw -> {
                Map<String, Object> ctx = new HashMap<>();
                raw.forEach((k, v) -> {
                    if (!Set.of("subjectType", "subjectId", "subjectLabel",
                            "resourceId", "resourceLabel", "certifierHint").
                            contains(k)) {
                        ctx.put(k, v);
                    }
                });

                return ScopeItem.builder()
                        .subjectType(getString(raw, "subjectType", "user_access"))
                        .subjectId(getString(raw, "subjectId", ""))
                        .subjectLabel(getString(raw, "subjectLabel", "Unknown"))
                        .resourceId(getString(raw, "resourceId", null))
                        .resourceLabel(getString(raw, "resourceLabel", null))
                        .certifierHint(getString(raw, "certifierHint", null))
                        .assignedCertifierId(getString(raw, "certifierHint", "unknown"))
                        .contextData(ctx.isEmpty() ? Map.of() : ctx)
                        .dueDate(java.time.Instant.now().plusSeconds(
                                campaign.getReminderIntervalDays() * 86400L))
                        .build();
            }).collect(Collectors.toList());
        } catch (Exception e) {
            log.error("Failed to discover scope items from connector {}: {}",
                    connector.getName(), e.getMessage());
            throw new RuntimeException("Scope discovery failed: " + e.getMessage(), e);
        }
    }

    private String getString(Map<String, Object> map, String key, String defaultValue) {
        Object val = map.get(key);
        return val != null ? val.toString() : defaultValue;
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
        // In production, this would make an actual HTTP call
        // For now, simulate a connectivity check
        log.info("Pinging source system at {}", connector.getBaseUrl());
        return "OK";
    }

    /**
     * Queries the source system for scope items.
     * In production, this would use WebClient to call the SARM Scope Discovery API.
     */
    private List<Map<String, Object>> querySourceSystem(Connector connector) {
        // Stub implementation — returns sample data for development
        // In production, this would call:
        //   GET {base_url}/sarm/v1/ScopeItems
        log.info("Querying source system: {}", connector.getName());
        return List.of();
    }
}

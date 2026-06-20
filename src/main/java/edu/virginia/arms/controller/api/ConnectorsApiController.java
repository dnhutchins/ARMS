package edu.virginia.arms.controller.api;

import edu.virginia.arms.dto.request.AuthSourceConnectorCreateRequest;
import edu.virginia.arms.dto.request.CertifierSourceConnectorCreateRequest;
import edu.virginia.arms.dto.request.ConnectorCreateRequest;
import edu.virginia.arms.dto.request.EmailConnectorCreateRequest;
import edu.virginia.arms.dto.response.ConnectorResponse;
import edu.virginia.arms.entity.AuthSourceConnector;
import edu.virginia.arms.entity.CertifierSourceConnector;
import edu.virginia.arms.entity.EmailConnector;
import edu.virginia.arms.entity.SarmSourceConnector;
import edu.virginia.arms.service.ConnectorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API controller for connector management.
 * Provides CRUD operations for all connector types under /api/v1/connectors.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/connectors")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class ConnectorsApiController {

    private final ConnectorService connectorService;

    // ==================== Unified List ====================

    /**
     * List all connectors across all types.
     * GET /api/v1/connectors
     */
    @GetMapping
    public ResponseEntity<List<ConnectorResponse>> listAllConnectors() {
        return ResponseEntity.ok(connectorService.listAllConnectors());
    }

    // ==================== SARM Source Connectors ====================

    /**
     * Create a new SARM source connector.
     * POST /api/v1/connectors
     */
    @PostMapping
    public ResponseEntity<SarmSourceConnector> createSarmSourceConnector(
            @Valid @RequestBody ConnectorCreateRequest request) {
        SarmSourceConnector connector = connectorService.registerConnector(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(connector);
    }

    /**
     * Get a SARM source connector by ID.
     * GET /api/v1/connectors/{id}
     */
    @GetMapping("/{id}")
    public ResponseEntity<SarmSourceConnector> getSarmSourceConnector(@PathVariable UUID id) {
        return ResponseEntity.ok(connectorService.getSarmSourceConnector(id));
    }

    /**
     * Update a SARM source connector.
     * PUT /api/v1/connectors/{id}
     */
    @PutMapping("/{id}")
    public ResponseEntity<SarmSourceConnector> updateSarmSourceConnector(
            @PathVariable UUID id, @Valid @RequestBody ConnectorCreateRequest request) {
        return ResponseEntity.ok(connectorService.updateConnector(id, request));
    }

    /**
     * Soft delete a SARM source connector.
     * DELETE /api/v1/connectors/{id}
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteSarmSourceConnector(@PathVariable UUID id) {
        connectorService.softDeleteConnector(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Test connectivity for a SARM source connector.
     * POST /api/v1/connectors/{id}/test
     */
    @PostMapping("/{id}/test")
    public ResponseEntity<SarmSourceConnector> testSarmSourceConnector(@PathVariable UUID id) {
        return ResponseEntity.ok(connectorService.testConnector(id));
    }

    // ==================== Email Connectors ====================

    /**
     * Create a new email connector.
     * POST /api/v1/connectors/email
     */
    @PostMapping("/email")
    public ResponseEntity<EmailConnector> createEmailConnector(
            @Valid @RequestBody EmailConnectorCreateRequest request) {
        EmailConnector connector = connectorService.registerEmailConnector(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(connector);
    }

    /**
     * Get an email connector by ID.
     * GET /api/v1/connectors/email/{id}
     */
    @GetMapping("/email/{id}")
    public ResponseEntity<EmailConnector> getEmailConnector(@PathVariable UUID id) {
        return ResponseEntity.ok(connectorService.getEmailConnector(id));
    }

    /**
     * Update an email connector.
     * PUT /api/v1/connectors/email/{id}
     */
    @PutMapping("/email/{id}")
    public ResponseEntity<EmailConnector> updateEmailConnector(
            @PathVariable UUID id, @Valid @RequestBody EmailConnectorCreateRequest request) {
        return ResponseEntity.ok(connectorService.updateEmailConnector(id, request));
    }

    /**
     * Soft delete an email connector.
     * DELETE /api/v1/connectors/email/{id}
     */
    @DeleteMapping("/email/{id}")
    public ResponseEntity<Void> deleteEmailConnector(@PathVariable UUID id) {
        connectorService.softDeleteEmailConnector(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Test connectivity for an email connector.
     * POST /api/v1/connectors/email/{id}/test
     */
    @PostMapping("/email/{id}/test")
    public ResponseEntity<EmailConnector> testEmailConnector(@PathVariable UUID id) {
        return ResponseEntity.ok(connectorService.testEmailConnector(id));
    }

    // ==================== Certifier Source Connectors ====================

    /**
     * Create a new certifier source connector.
     * POST /api/v1/connectors/certifier-source
     */
    @PostMapping("/certifier-source")
    public ResponseEntity<CertifierSourceConnector> createCertifierSourceConnector(
            @Valid @RequestBody CertifierSourceConnectorCreateRequest request) {
        CertifierSourceConnector connector = connectorService.registerCertifierSourceConnector(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(connector);
    }

    /**
     * Get a certifier source connector by ID.
     * GET /api/v1/connectors/certifier-source/{id}
     */
    @GetMapping("/certifier-source/{id}")
    public ResponseEntity<CertifierSourceConnector> getCertifierSourceConnector(@PathVariable UUID id) {
        return ResponseEntity.ok(connectorService.getCertifierSourceConnector(id));
    }

    /**
     * Update a certifier source connector.
     * PUT /api/v1/connectors/certifier-source/{id}
     */
    @PutMapping("/certifier-source/{id}")
    public ResponseEntity<CertifierSourceConnector> updateCertifierSourceConnector(
            @PathVariable UUID id, @Valid @RequestBody CertifierSourceConnectorCreateRequest request) {
        return ResponseEntity.ok(connectorService.updateCertifierSourceConnector(id, request));
    }

    /**
     * Soft delete a certifier source connector.
     * DELETE /api/v1/connectors/certifier-source/{id}
     */
    @DeleteMapping("/certifier-source/{id}")
    public ResponseEntity<Void> deleteCertifierSourceConnector(@PathVariable UUID id) {
        connectorService.softDeleteCertifierSourceConnector(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Test connectivity for a certifier source connector.
     * POST /api/v1/connectors/certifier-source/{id}/test
     */
    @PostMapping("/certifier-source/{id}/test")
    public ResponseEntity<CertifierSourceConnector> testCertifierSourceConnector(@PathVariable UUID id) {
        return ResponseEntity.ok(connectorService.testCertifierSourceConnector(id));
    }

    // ==================== Auth Source Connectors ====================

    /**
     * Create a new auth source connector.
     * POST /api/v1/connectors/auth-source
     */
    @PostMapping("/auth-source")
    public ResponseEntity<AuthSourceConnector> createAuthSourceConnector(
            @Valid @RequestBody AuthSourceConnectorCreateRequest request) {
        AuthSourceConnector connector = connectorService.registerAuthSourceConnector(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(connector);
    }

    /**
     * Get an auth source connector by ID.
     * GET /api/v1/connectors/auth-source/{id}
     */
    @GetMapping("/auth-source/{id}")
    public ResponseEntity<AuthSourceConnector> getAuthSourceConnector(@PathVariable UUID id) {
        return ResponseEntity.ok(connectorService.getAuthSourceConnector(id));
    }

    /**
     * Update an auth source connector.
     * PUT /api/v1/connectors/auth-source/{id}
     */
    @PutMapping("/auth-source/{id}")
    public ResponseEntity<AuthSourceConnector> updateAuthSourceConnector(
            @PathVariable UUID id, @Valid @RequestBody AuthSourceConnectorCreateRequest request) {
        return ResponseEntity.ok(connectorService.updateAuthSourceConnector(id, request));
    }

    /**
     * Soft delete an auth source connector.
     * DELETE /api/v1/connectors/auth-source/{id}
     */
    @DeleteMapping("/auth-source/{id}")
    public ResponseEntity<Void> deleteAuthSourceConnector(@PathVariable UUID id) {
        connectorService.softDeleteAuthSourceConnector(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Test connectivity for an auth source connector.
     * POST /api/v1/connectors/auth-source/{id}/test
     */
    @PostMapping("/auth-source/{id}/test")
    public ResponseEntity<AuthSourceConnector> testAuthSourceConnector(@PathVariable UUID id) {
        return ResponseEntity.ok(connectorService.testAuthSourceConnector(id));
    }
}

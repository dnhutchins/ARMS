package edu.virginia.arms.controller.api;

import edu.virginia.arms.dto.request.SarmConnectorHandshakeRequest;
import edu.virginia.arms.dto.request.ConnectorCreateRequest;
import edu.virginia.arms.entity.SarmSourceConnector;
import edu.virginia.arms.service.ConnectorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API for Connector management.
 * All paths under /arms/api/v1/connectors.
 */
@RestController("apiConnectorController")
@RequestMapping("/arms/api/v1/connectors")
@RequiredArgsConstructor
@Tag(name = "Connector API", description = "Source system connector endpoints")
@PreAuthorize("hasRole('ADMIN')")
public class ConnectorController {

    private final ConnectorService connectorService;

    @Operation(summary = "List all SARM source connectors")
    @GetMapping
    public List<SarmSourceConnector> listConnectors() {
        return connectorService.listSarmSourceConnectors();
    }

    @Operation(summary = "Register a new SARM source connector")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ResponseEntity<SarmSourceConnector> createConnector(@Valid @RequestBody ConnectorCreateRequest request) {
        SarmSourceConnector connector = connectorService.registerConnector(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(connector);
    }

    @Operation(summary = "Register a SARM source by performing the capability exchange (SARM §4.7)")
    @PostMapping("/register")
    public ResponseEntity<SarmSourceConnector> register(@Valid @RequestBody SarmConnectorHandshakeRequest request) {
        SarmSourceConnector connector = connectorService.registerWithHandshake(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(connectorService.confirmHandshake(connector.getId()));
    }

    @Operation(summary = "Test a connector's connectivity")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{id}/test")
    public SarmSourceConnector testConnector(@PathVariable UUID id) {
        return connectorService.testConnector(id);
    }
}

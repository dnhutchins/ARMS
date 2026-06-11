package edu.virginia.arms.controller.api;

import edu.virginia.arms.dto.request.ConnectorCreateRequest;
import edu.virginia.arms.entity.Connector;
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
public class ConnectorController {

    private final ConnectorService connectorService;

    @Operation(summary = "List all connectors")
    @GetMapping
    public List<Connector> listConnectors() {
        return connectorService.listConnectors();
    }

    @Operation(summary = "Create a new connector")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ResponseEntity<Connector> createConnector(@Valid @RequestBody ConnectorCreateRequest request) {
        Connector connector = Connector.builder()
                .name(request.getName())
                .type(request.getType())
                .baseUrl(request.getBaseUrl())
                .authMethod(request.getAuthMethod())
                .credentials(request.getCredentials())
                .config(request.getConfig())
                .description(request.getDescription())
                .active(true)
                .build();
        connector = connectorService.createConnector(connector);
        return ResponseEntity.status(HttpStatus.CREATED).body(connector);
    }

    @Operation(summary = "Test a connector's connectivity")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{id}/test")
    public Connector testConnector(@PathVariable UUID id) {
        return connectorService.testConnector(id);
    }
}

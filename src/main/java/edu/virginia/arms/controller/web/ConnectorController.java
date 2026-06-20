package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.AuthSourceConnectorCreateRequest;
import edu.virginia.arms.dto.request.CertifierSourceConnectorCreateRequest;
import edu.virginia.arms.dto.request.ConnectorCreateRequest;
import edu.virginia.arms.dto.request.EmailConnectorCreateRequest;
import edu.virginia.arms.dto.response.ConnectorResponse;
import edu.virginia.arms.dto.response.SarmCapabilitiesResponse;
import edu.virginia.arms.dto.response.SarmScopeItem;
import edu.virginia.arms.entity.AuthSourceConnector;
import edu.virginia.arms.entity.CertifierSourceConnector;
import edu.virginia.arms.entity.EmailConnector;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.entity.Campaign;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.repository.CampaignRunRepository;
import edu.virginia.arms.service.CampaignService;
import edu.virginia.arms.entity.SarmSourceConnector;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.repository.CampaignRepository;
import edu.virginia.arms.service.ConnectorService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Web-facing Thymeleaf controllers for SARM source connector management.
 * Provides connector CRUD, handshake, scope item discovery, and item management pages under /connectors.
 *
 * After the unified connector model, all connectors are SARM source connectors.
 * The old type-specific connectors (Email, CertifierSource, AuthSource) have been removed.
 */
@Slf4j
@Controller("webConnectorController")
@RequestMapping("/connectors")
@RequiredArgsConstructor
public class ConnectorController {

    private static final Map<String, String> CONNECTOR_STATUS_LABELS = Map.of(
            "ACTIVE", "Active",
            "INACTIVE", "Inactive",
            "ERROR", "Error",
            "HANDSHAKING", "Handshaking"
    );

    private static final Map<String, String> CONNECTOR_STATUS_BADGES = Map.of(
            "ACTIVE", "badge-arms-active",
            "INACTIVE", "badge-arms-inactive",
            "ERROR", "badge-arms-error",
            "HANDSHAKING", "badge-arms-warning"
    );

    private static final Map<String, String> AUTH_METHOD_LABELS = Map.of(
            "BEARER_TOKEN", "Bearer Token",
            "OAUTH2", "OAuth 2.0",
            "API_KEY", "API Key",
            "BASIC_AUTH", "Basic Auth"
    );

    private static final Map<String, String> CONNECTOR_TYPE_ICONS = Map.of(
            "SARM_SOURCE", "bi-globe",
            "EMAIL", "bi-envelope",
            "CERTIFIER_SOURCE", "bi-people",
            "AUTH_SOURCE", "bi-shield-lock"
    );

    private static final Map<String, String> CONNECTOR_TYPE_BADGES = Map.of(
            "SARM_SOURCE", "badge-arms-info",
            "EMAIL", "badge-arms-warning",
            "CERTIFIER_SOURCE", "badge-arms-active",
            "AUTH_SOURCE", "badge-arms-error"
    );

    private final ConnectorService connectorService;
    private final CampaignService campaignService;
    private final CampaignRepository campaignRepository;
    private final CampaignRunRepository campaignRunRepository;
    private final ObjectMapper objectMapper;

    // ==================== List ====================

    /**
     * List all active SARM source connectors.
     * GET /connectors
     */
    @GetMapping(produces = MediaType.TEXT_HTML_VALUE)
    public String listConnectors(Model model) {
        List<ConnectorResponse> connectors = connectorService.listAllConnectors();
        model.addAttribute("connectors", connectors);
        model.addAttribute("pageTitle", "Connectors");
        model.addAttribute("CONNECTOR_STATUS_LABELS", CONNECTOR_STATUS_LABELS);
        model.addAttribute("CONNECTOR_STATUS_BADGES", CONNECTOR_STATUS_BADGES);
        model.addAttribute("CONNECTOR_TYPE_ICONS", CONNECTOR_TYPE_ICONS);
        model.addAttribute("CONNECTOR_TYPE_BADGES", CONNECTOR_TYPE_BADGES);
        return "connectors";
    }

    // ==================== Create ====================

    /**
     * Show connector type selection page.
     * GET /connectors/new/type-select
     */
    @GetMapping("/new/type-select")
    @PreAuthorize("hasRole('ADMIN')")
    public String showTypeSelect(Model model) {
        model.addAttribute("pageTitle", "Register New Connector");
        return "connector-type-select";
    }

    /**
     * Show new SARM source connector form.
     * GET /connectors/new/sarm-source
     */
    @GetMapping("/new/sarm-source")
    @PreAuthorize("hasRole('ADMIN')")
    public String newSarmSourceForm(Model model) {
        model.addAttribute("connector", new ConnectorCreateRequest());
        model.addAttribute("action", "/connectors");
        model.addAttribute("pageTitle", "Register SARM Source Connector");
        model.addAttribute("AUTH_METHOD_LABELS", AUTH_METHOD_LABELS);
        return "connector-form";
    }

    /**
     * Show new Email (SMTP) connector form.
     * GET /connectors/new/email
     */
    @GetMapping("/new/email")
    @PreAuthorize("hasRole('ADMIN')")
    public String newEmailForm(Model model) {
        model.addAttribute("connector", new EmailConnectorCreateRequest());
        model.addAttribute("pageTitle", "Email (SMTP) Connector");
        return "connector-form-email";
    }

    /**
     * Show new Certifier Source connector form.
     * GET /connectors/new/certifier-source
     */
    @GetMapping("/new/certifier-source")
    @PreAuthorize("hasRole('ADMIN')")
    public String newCertifierSourceForm(Model model) {
        model.addAttribute("connector", new CertifierSourceConnectorCreateRequest());
        model.addAttribute("pageTitle", "Certifier Source Connector");
        return "connector-form-certifier";
    }

    /**
     * Show new Auth Source connector form.
     * GET /connectors/new/auth-source
     */
    @GetMapping("/new/auth-source")
    @PreAuthorize("hasRole('ADMIN')")
    public String newAuthSourceForm(Model model) {
        model.addAttribute("connector", new AuthSourceConnectorCreateRequest());
        model.addAttribute("pageTitle", "Auth Source Connector");
        return "connector-form-auth";
    }

    /**
     * Show new connector form (legacy — redirects to type selection).
     * GET /connectors/new
     */
    @GetMapping("/new")
    @PreAuthorize("hasRole('ADMIN')")
    public String newConnectorFormRedirect() {
        return "redirect:/connectors/new/type-select";
    }

    /**
     * Create a new SARM source connector.
     * POST /connectors
     */
    @PostMapping(produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String createConnector(@Valid @ModelAttribute("connector") ConnectorCreateRequest request,
                                   BindingResult result,
                                   RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/new/sarm-source";
        }
        try {
            SarmSourceConnector connector = connectorService.registerConnector(request);
            redirectAttributes.addFlashAttribute("message", "Connector '" + connector.getName() + "' registered.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/new/sarm-source";
        }
    }

    /**
     * Create a new Email (SMTP) connector.
     * POST /connectors/email
     */
    @PostMapping(value = "/email", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String createEmailConnector(@Valid @ModelAttribute("connector") EmailConnectorCreateRequest request,
                                        BindingResult result,
                                        RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/new/email";
        }
        try {
            EmailConnector connector = connectorService.registerEmailConnector(request);
            redirectAttributes.addFlashAttribute("message", "Email connector '" + connector.getName() + "' registered.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/new/email";
        }
    }

    /**
     * Create a new Certifier Source connector.
     * POST /connectors/certifier-source
     */
    @PostMapping(value = "/certifier-source", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String createCertifierSourceConnector(@Valid @ModelAttribute("connector") CertifierSourceConnectorCreateRequest request,
                                                  BindingResult result,
                                                  RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/new/certifier-source";
        }
        try {
            CertifierSourceConnector connector = connectorService.registerCertifierSourceConnector(request);
            redirectAttributes.addFlashAttribute("message", "Certifier source connector '" + connector.getName() + "' registered.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/new/certifier-source";
        }
    }

    /**
     * Create a new Auth Source connector.
     * POST /connectors/auth-source
     */
    @PostMapping(value = "/auth-source", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String createAuthSourceConnector(@Valid @ModelAttribute("connector") AuthSourceConnectorCreateRequest request,
                                             BindingResult result,
                                             RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/new/auth-source";
        }
        try {
            AuthSourceConnector connector = connectorService.registerAuthSourceConnector(request);
            redirectAttributes.addFlashAttribute("message", "Auth source connector '" + connector.getName() + "' registered.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/new/auth-source";
        }
    }

    // ==================== Edit ====================

    /**
     * Show edit connector form.
     * GET /connectors/{id}/edit
     */
    @GetMapping("/{id}/edit")
    @PreAuthorize("hasRole('ADMIN')")
    public String editConnectorForm(@PathVariable UUID id, Model model) {
        ConnectorResponse response = connectorService.getConnectorById(id);
        ConnectorCreateRequest request = new ConnectorCreateRequest();
        request.setId(response.getId());
        request.setName(response.getName());
        request.setBaseUrl(response.getBaseUrl());
        request.setAuthMethod(response.getAuthMethod());
        request.setCredentials(response.getCredentialsJson());
        request.setConfig(response.getConfigJson());
        request.setDescription(response.getDescription());
        request.setStatus(response.getStatus());
        addEditFormAttrs(model, id);
        model.addAttribute("connector", request);
        model.addAttribute("AUTH_METHOD_LABELS", AUTH_METHOD_LABELS);
        return "connector-form";
    }

    /**
     * Update a SARM source connector.
     * PUT /connectors/{id}
     */
    @PutMapping(value = "/{id}", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String updateConnector(@PathVariable UUID id,
                                   @Valid @ModelAttribute("connector") ConnectorCreateRequest request,
                                   BindingResult result,
                                   RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/" + id + "/edit";
        }
        try {
            SarmSourceConnector connector = connectorService.updateConnector(id, request);
            redirectAttributes.addFlashAttribute("message", "Connector '" + connector.getName() + "' updated.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/" + id + "/edit";
        }
    }

    // ==================== Delete ====================

    /**
     * Soft delete a connector.
     * DELETE /connectors/{id}
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public String deleteConnector(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            connectorService.softDeleteConnector(id);
            redirectAttributes.addFlashAttribute("message", "Connector deleted.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/connectors";
    }

    // ==================== Handshake ====================

    /**
     * Initiate handshake with a SARM source system.
     * GET /connectors/{id}/handshake
     */
    @GetMapping("/{id}/handshake")
    @PreAuthorize("hasRole('ADMIN')")
    public String handshake(@PathVariable UUID id,
                             RedirectAttributes redirectAttributes) {
        try {
            connectorService.performHandshake(id);
            return "redirect:/connectors/" + id + "/confirm-handshake";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Handshake failed: " + e.getMessage());
            return "redirect:/connectors/" + id + "/edit";
        }
    }

    /**
     * Show handshake confirmation page with stored response details.
     * GET /connectors/{id}/confirm-handshake
     */
    @GetMapping("/{id}/confirm-handshake")
    @PreAuthorize("hasRole('ADMIN')")
    public String showConfirmHandshake(@PathVariable UUID id, Model model) {
        SarmSourceConnector connector = connectorService.getSarmSourceConnector(id);
        Map<String, Object> pending = connector.getPendingHandshakeResponse();
        if (pending == null) {
            model.addAttribute("error", "No pending handshake for this connector. Perform handshake first.");
            return "connectors";
        }
        model.addAttribute("connector", connector);
        model.addAttribute("handshakeResponse", pending);
        return "connector-confirm-handshake";
    }

    /**
     * Confirm handshake and persist results.
     * POST /connectors/{id}/confirm-handshake
     */
    @PostMapping(value = "/{id}/confirm-handshake", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String confirmHandshake(@PathVariable UUID id,
                                    RedirectAttributes redirectAttributes) {
        try {
            SarmSourceConnector connector = connectorService.confirmHandshake(id);
            redirectAttributes.addFlashAttribute("message",
                    "Connector '" + connector.getName() + "' handshake confirmed. Status: " + connector.getStatus());
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Handshake confirmation failed: " + e.getMessage());
            return "redirect:/connectors/" + id + "/confirm-handshake";
        }
    }

    // ==================== Scope Item Discovery ====================

    /**
     * Discover scope items from a SARM source system and start a campaign run.
     * GET /connectors/{id}/discover
     */
    @GetMapping("/{id}/discover")
    @PreAuthorize("hasRole('ADMIN')")
    public String discoverForm(@PathVariable UUID id, Model model) {
        SarmSourceConnector connector = connectorService.getSarmSourceConnector(id);
        List<Campaign> campaigns = campaignRepository.findAll();
        model.addAttribute("connector", connector);
        model.addAttribute("campaigns", campaigns);
        model.addAttribute("pageTitle", "Discover Scope Items");
        return "connector-discover";
    }

    /**
     * Execute scope item discovery (POST from discover form).
     * POST /connectors/{id}/discover
     */
    @PostMapping(value = "/{id}/discover", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String discoverItems(@PathVariable UUID id,
                                 @RequestParam UUID campaignId,
                                 RedirectAttributes redirectAttributes) {
        try {
            CampaignRun run = campaignService.startCampaignRun(campaignId);
            int count = connectorService.discoverScopeItems(id, run.getId());
            redirectAttributes.addFlashAttribute("message",
                    "Discovered " + count + " scope items from connector.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Discovery failed: " + e.getMessage());
            return "redirect:/connectors/" + id + "/discover";
        }
    }

    // ==================== Discovered Scope Items ====================

    /**
     * List scope items discovered by a connector for a campaign run.
     * GET /connectors/{id}/discover/{runId}/items
     */
    @GetMapping("/{id}/discover/{runId}/items")
    @PreAuthorize("hasRole('ADMIN')")
    public String listDiscoveredItems(@PathVariable UUID id,
                                       @PathVariable UUID runId,
                                       Model model) {
        List<ScopeItem> items = connectorService.getDiscoveredScopeItems(runId);
        model.addAttribute("items", items);
        model.addAttribute("connectorId", id);
        model.addAttribute("campaignRunId", runId);
        model.addAttribute("pageTitle", "Discovered Scope Items");
        return "connector-items";
    }

    // ==================== Retrieved Scope Items (deprecated) ====================

    /**
     * List scope items retrieved by a connector (old-style, pre-campaign-run).
     * GET /connectors/{id}/items
     */
    @GetMapping("/{id}/items")
    @PreAuthorize("hasRole('ADMIN')")
    public String listRetrievedItems(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        // Deprecated: scope items are now managed via campaign runs
        redirectAttributes.addFlashAttribute("message", "Scope items are now managed via campaign runs.");
        return "redirect:/connectors";
    }

    // ==================== Helpers ====================

    private void addEditFormAttrs(Model model, UUID id) {
        model.addAttribute("action", "/connectors/" + id);
        model.addAttribute("method", "put");
        model.addAttribute("pageTitle", "Edit Connector");
    }
}

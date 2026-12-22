package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.AuthSourceConnectorCreateRequest;
import edu.virginia.arms.dto.request.CampaignRunCreateRequest;
import edu.virginia.arms.dto.request.CertifierSourceConnectorCreateRequest;
import edu.virginia.arms.dto.request.ConnectorCreateRequest;
import edu.virginia.arms.dto.request.EmailConnectorCreateRequest;
import edu.virginia.arms.dto.request.SarmConnectorEditRequest;
import edu.virginia.arms.dto.request.SarmConnectorHandshakeRequest;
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
     * Show new SARM source connector handshake form.
     * GET /connectors/new/sarm-source
     */
    @GetMapping("/new/sarm-source")
    @PreAuthorize("hasRole('ADMIN')")
    public String newSarmSourceForm(Model model) {
        model.addAttribute("connector", new SarmConnectorHandshakeRequest());
        model.addAttribute("pageTitle", "Register SARM Source Connector");
        return "connector-form-handshake";
    }

    /**
     * Register a new SARM source connector and immediately perform the
     * /capabilities handshake. On success, redirects to the confirmation page.
     * POST /connectors/register
     */
    @PostMapping(value = "/register", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String registerConnector(@Valid @ModelAttribute("connector") SarmConnectorHandshakeRequest request,
                                     BindingResult result,
                                     RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/new/sarm-source";
        }
        try {
            SarmSourceConnector connector = connectorService.registerWithHandshake(request);
            // If handshake already completed during registration, go straight to list
            if (connector.getPendingHandshakeResponse() == null) {
                redirectAttributes.addFlashAttribute("message", "Connector '" + connector.getName() + "' registered and handshake completed.");
                return "redirect:/connectors";
            }
            return "redirect:/connectors/" + connector.getId() + "/confirm-handshake";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Registration failed: " + e.getMessage());
            return "redirect:/connectors/new/sarm-source";
        }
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
            redirectAttributes.addFlashAttribute("message", "Auth source connector '" + connector.getName()
                    + "' registered. Give the addresses below to the identity provider's administrator.");
            return "redirect:/connectors/" + connector.getId() + "/edit";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/new/auth-source";
        }
    }

    /**
     * Cancel a pending handshake — delete the temporary connector.
     * GET /connectors/{id}/cancel-handshake
     */
    @GetMapping("/{id}/cancel-handshake")
    @PreAuthorize("hasRole('ADMIN')")
    public String cancelHandshake(@PathVariable UUID id, RedirectAttributes redirectAttributes) {
        try {
            connectorService.deletePendingHandshakeConnector(id);
            redirectAttributes.addFlashAttribute("message", "Connector registration cancelled.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Failed to cancel: " + e.getMessage());
        }
        return "redirect:/connectors";
    }

    // ==================== Edit ====================

    /**
     * Show edit connector form.
     * GET /connectors/{id}/edit
     */
    @GetMapping("/{id}/edit")
    @PreAuthorize("hasRole('ADMIN')")
    public String editConnectorForm(@PathVariable UUID id, Model model) {
        String type = connectorService.getConnectorById(id).getConnectorType();
        if ("AUTH_SOURCE".equals(type)) {
            if (!model.containsAttribute("connector")) {
                model.addAttribute("connector", connectorService.authSourceForm(id));
            }
            model.addAttribute("action", "/connectors/auth-source/" + id);
            model.addAttribute("method", "put");
            model.addAttribute("connectorId", id);
            // What the identity provider's administrator needs to register ARMS.
            model.addAttribute("baseUrl", org.springframework.web.servlet.support.ServletUriComponentsBuilder
                    .fromCurrentContextPath().build().toUriString());
            model.addAttribute("pageTitle", "Edit Auth Source Connector");
            return "connector-form-auth";
        }
        if ("EMAIL".equals(type)) {
            if (!model.containsAttribute("connector")) {
                model.addAttribute("connector", connectorService.emailForm(id));
            }
            model.addAttribute("action", "/connectors/email/" + id);
            model.addAttribute("method", "put");
            model.addAttribute("connectorId", id);
            model.addAttribute("pageTitle", "Edit Email (SMTP) Connector");
            return "connector-form-email";
        }
        SarmSourceConnector connector = connectorService.getSarmSourceConnector(id);
        SarmConnectorEditRequest request = new SarmConnectorEditRequest();
        request.setId(connector.getId());
        request.setName(connector.getName());
        request.setBaseUrl(connector.getBaseUrl());
        // The stored token is never sent to the browser; a blank field keeps it.
        request.setStatus(connector.getStatus().name());
        addEditFormAttrs(model, id);
        model.addAttribute("connector", request);
        return "connector-form-edit";
    }

    /**
     * Update a SARM source connector.
     * PUT /connectors/{id}
     */
    @PutMapping(value = "/{id}", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String updateConnector(@PathVariable UUID id,
                                   @Valid @ModelAttribute("connector") SarmConnectorEditRequest request,
                                   BindingResult result,
                                   RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/" + id + "/edit";
        }
        try {
            SarmSourceConnector connector = connectorService.updateSarmConnector(id, request);
            redirectAttributes.addFlashAttribute("message", "Connector '" + connector.getName() + "' updated.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/" + id + "/edit";
        }
    }

    /** PUT /connectors/auth-source/{id} */
    @PutMapping(value = "/auth-source/{id}", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String updateAuthSourceConnector(@PathVariable UUID id,
                                            @Valid @ModelAttribute("connector") AuthSourceConnectorCreateRequest request,
                                            BindingResult result, RedirectAttributes redirectAttributes) {
        try {
            if (result.hasErrors()) {
                throw new IllegalArgumentException(result.getAllErrors().get(0).getDefaultMessage());
            }
            AuthSourceConnector connector = connectorService.updateAuthSourceConnector(id, request);
            redirectAttributes.addFlashAttribute("message", "Auth source connector '" + connector.getName() + "' updated.");
            return "redirect:/connectors";
        } catch (Exception e) {
            request.setClientSecretEncrypted(null); // never round-trip a secret through a redirect
            redirectAttributes.addFlashAttribute("connector", request);
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/" + id + "/edit";
        }
    }

    /** PUT /connectors/email/{id} */
    @PutMapping(value = "/email/{id}", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String updateEmailConnector(@PathVariable UUID id,
                                       @Valid @ModelAttribute("connector") EmailConnectorCreateRequest request,
                                       BindingResult result, RedirectAttributes redirectAttributes) {
        try {
            if (result.hasErrors()) {
                throw new IllegalArgumentException(result.getAllErrors().get(0).getDefaultMessage());
            }
            EmailConnector connector = connectorService.updateEmailConnector(id, request);
            redirectAttributes.addFlashAttribute("message", "Email connector '" + connector.getName() + "' updated.");
            return "redirect:/connectors";
        } catch (Exception e) {
            request.setPasswordEncrypted(null);
            redirectAttributes.addFlashAttribute("connector", request);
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
                                    @RequestParam(required = false) String cancel,
                                    RedirectAttributes redirectAttributes) {
        try {
            if ("true".equals(cancel)) {
                connectorService.deletePendingHandshakeConnector(id);
                redirectAttributes.addFlashAttribute("message", "Connector registration cancelled.");
                return "redirect:/connectors";
            }
            SarmSourceConnector connector = connectorService.confirmHandshake(id);
            redirectAttributes.addFlashAttribute("message",
                    "Connector '" + connector.getName() + "' registered. Status: " + connector.getStatus());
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
     * Scope items are discovered at the campaign level, not the run level.
     */
    @PostMapping(value = "/{id}/discover", produces = MediaType.TEXT_HTML_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    public String discoverItems(@PathVariable UUID id,
                                 @RequestParam UUID campaignId,
                                 RedirectAttributes redirectAttributes) {
        try {
            // Fetch items from the source system
            List<SarmScopeItem> sarmItems = connectorService.fetchScopeItemsForCampaign(campaignId).items();
            // Confirm and persist them at the campaign level
            int count = connectorService.confirmScopeItems(campaignId, sarmItems);
            redirectAttributes.addFlashAttribute("message",
                    "Discovered " + count + " scope items for campaign from connector.");
            return "redirect:/campaigns/" + campaignId;
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", "Discovery failed: " + e.getMessage());
            return "redirect:/connectors/" + id + "/discover";
        }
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

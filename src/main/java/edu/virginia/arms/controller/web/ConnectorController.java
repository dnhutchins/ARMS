package edu.virginia.arms.controller.web;

import edu.virginia.arms.dto.request.ConnectorCreateRequest;
import edu.virginia.arms.entity.Connector;
import edu.virginia.arms.exception.ResourceNotFoundException;
import edu.virginia.arms.repository.ConnectorRepository;
import edu.virginia.arms.service.ConnectorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/**
 * Web-facing Thymeleaf controllers for connector management.
 * Provides the connector CRUD pages under /connectors.
 */
@Controller("webConnectorController")
@RequestMapping("/connectors")
@RequiredArgsConstructor
public class ConnectorController {

    private final ConnectorService connectorService;
    private final ConnectorRepository connectorRepository;

    /**
     * List all active connectors.
     * GET /connectors
     */
    @GetMapping
    public String listConnectors(Model model) {
        model.addAttribute("connectors", connectorRepository.findByActiveTrueAndDeletedAtIsNull());
        model.addAttribute("pageTitle", "Connectors");
        return "connectors";
    }

    /**
     * Create new connector form.
     * GET /connectors/new
     */
    @GetMapping("/new")
    @PreAuthorize("hasRole('ADMIN')")
    public String newConnectorForm(Model model) {
        model.addAttribute("connector", new ConnectorCreateRequest());
        model.addAttribute("pageTitle", "Register Connector");
        return "connector-form";
    }

    /**
     * Create a new connector.
     * POST /connectors
     */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public String createConnector(@Valid @ModelAttribute("connector") ConnectorCreateRequest request,
                                   BindingResult result,
                                   RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/new";
        }
        try {
            Connector connector = connectorService.registerConnector(request);
            redirectAttributes.addFlashAttribute("message", "Connector '" + connector.getName() + "' registered.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/new";
        }
    }

    /**
     * Edit connector form.
     * GET /connectors/{id}
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public String editConnectorForm(@PathVariable UUID id, Model model) {
        Connector connector = connectorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Connector", id.toString()));
        model.addAttribute("connector", connector);
        model.addAttribute("pageTitle", "Edit Connector: " + connector.getName());
        return "connector-form";
    }

    /**
     * Update a connector.
     * PUT /connectors/{id}
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public String updateConnector(@PathVariable UUID id,
                                   @Valid @ModelAttribute("connector") ConnectorCreateRequest request,
                                   BindingResult result,
                                   RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.connector", result);
            redirectAttributes.addFlashAttribute("connector", request);
            return "redirect:/connectors/" + id;
        }
        try {
            Connector connector = connectorService.updateConnector(id, request);
            redirectAttributes.addFlashAttribute("message", "Connector '" + connector.getName() + "' updated.");
            return "redirect:/connectors";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/connectors/" + id;
        }
    }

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
}

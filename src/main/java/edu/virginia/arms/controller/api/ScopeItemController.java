package edu.virginia.arms.controller.api;

import org.springframework.security.core.Authentication;
import edu.virginia.arms.security.DecisionActor;
import edu.virginia.arms.dto.request.DecisionRequest;
import edu.virginia.arms.dto.response.DecisionResponse;
import edu.virginia.arms.dto.response.ScopeItemResponse;
import edu.virginia.arms.entity.CampaignRun;
import edu.virginia.arms.entity.Decision;
import edu.virginia.arms.entity.ScopeItem;
import edu.virginia.arms.service.CampaignService;
import edu.virginia.arms.service.DecisionService;
import edu.virginia.arms.service.ScopeItemService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.UUID;

/**
 * REST API for ScopeItem and Decision management.
 * All paths under /arms/api/v1/.
 */
@RestController
@RequestMapping("/arms/api/v1")
@RequiredArgsConstructor
@Tag(name = "ScopeItem API", description = "Scope item and decision endpoints")
public class ScopeItemController {

    private final ScopeItemService scopeItemService;
    private final DecisionService decisionService;
    private final CampaignService campaignService;

    @Operation(summary = "Get scope items for a campaign run")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAMPAIGN_MANAGER', 'AUDITOR')")
    @GetMapping("/runs/{runId}/scope-items")
    public Page<ScopeItem> listScopeItems(
            @PathVariable UUID runId,
            @RequestParam(required = false) String subjectType,
            @RequestParam(required = false) String status,
            @PageableDefault(size = 100) Pageable pageable) {
        // Scope items are at the campaign level — resolve run to its campaign
        CampaignRun run = campaignService.getRun(runId);
        return scopeItemService.listScopeItems(run.getCampaign().getId(), subjectType, status, pageable);
    }

    @Operation(summary = "Get a single scope item")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAMPAIGN_MANAGER', 'AUDITOR')")
    @GetMapping("/scope-items/{id}")
    public ResponseEntity<ScopeItem> getScopeItem(
            @PathVariable UUID id,
            @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
        ScopeItem item = scopeItemService.getScopeItem(id);

        // ETag for caching (SARM spec §3.2)
        String etag = "\"v" + item.getVersion() + "-" + item.getUpdatedAt().toEpochMilli() + "\"";
        if (ifNoneMatch != null && ifNoneMatch.equals(etag)) {
            return ResponseEntity.status(304).build();
        }

        return ResponseEntity.ok()
                .header("ETag", etag)
                .body(item);
    }

    @Operation(summary = "Record a decision on a scope item")
    @PostMapping("/scope-items/{id}/decisions")
    public Decision recordDecision(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request,
                                   Authentication principal) {
        return decisionService.recordDecision(id, request, DecisionActor.from(principal));
    }

    @Operation(summary = "Get decisions for a scope item")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAMPAIGN_MANAGER', 'AUDITOR')")
    @GetMapping("/scope-items/{id}/decisions")
    public Page<Decision> getDecisions(
            @PathVariable UUID id,
            @PageableDefault(size = 50) Pageable pageable) {
        return scopeItemService.getDecisionsForScopeItem(id, pageable);
    }

    @Operation(summary = "Get decisions for a campaign run")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAMPAIGN_MANAGER', 'AUDITOR')")
    @GetMapping("/runs/{runId}/decisions")
    public Page<Decision> getDecisionsForRun(
            @PathVariable UUID runId,
            @PageableDefault(size = 100) Pageable pageable) {
        return scopeItemService.getDecisionsForRun(runId, pageable);
    }

    @Operation(summary = "Get a campaign run")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAMPAIGN_MANAGER', 'AUDITOR')")
    @GetMapping("/runs/{runId}")
    public CampaignRun getRun(@PathVariable UUID runId) {
        return campaignService.getRun(runId);
    }

    @Operation(summary = "Get run report")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAMPAIGN_MANAGER', 'AUDITOR')")
    @GetMapping("/runs/{runId}/report")
    public CampaignRun getReport(@PathVariable UUID runId) {
        return campaignService.getRun(runId);
    }
}

package edu.virginia.arms.controller.api;

import org.springframework.security.access.prepost.PreAuthorize;
import edu.virginia.arms.dto.response.InterceptCheckResponse;
import edu.virginia.arms.service.InterceptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * Intercept Check API (SARM spec §6).
 * Called by Identity Providers during authentication to determine
 * if a user has pending attestations.
 *
 * Performance target: p99 < 500ms. Must fail-open.
 * Caching recommended with TTL up to 60 seconds.
 */
@Slf4j
@RestController("apiInterceptController")
@RequestMapping("/arms/api/v1/intercept")
@RequiredArgsConstructor
@Tag(name = "Intercept API", description = "Intercept check endpoint for IdP integration")
public class InterceptController {

    private final InterceptService interceptService;

    @Operation(summary = "Check if a user has pending attestations")
    @PreAuthorize("hasAnyRole('ADMIN', 'CAMPAIGN_MANAGER', 'AUDITOR')")
    @GetMapping("/check")
    public ResponseEntity<InterceptCheckResponse> check(
            @RequestParam String subject,
            @RequestParam(required = false) String audience,
            @RequestParam(required = false) String context,
            HttpServletRequest request) {

        long start = System.currentTimeMillis();

        InterceptCheckResponse response = interceptService.checkIntercept(subject, audience);

        long elapsed = System.currentTimeMillis() - start;
        log.debug("Intercept check for {} took {}ms (audience: {})", subject, elapsed, audience);

        // SARM §6.4: caching with TTL up to 60s recommended
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(60, java.util.concurrent.TimeUnit.SECONDS).cachePrivate())
                .header("X-ARMS-Latency", String.valueOf(elapsed))
                .body(response);
    }

    @Operation(summary = "Health check for intercept endpoint")
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of(
                "status", "healthy",
                "service", "arms-intercept"
        ));
    }
}

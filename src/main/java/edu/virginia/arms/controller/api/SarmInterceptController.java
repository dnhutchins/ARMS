package edu.virginia.arms.controller.api;

import edu.virginia.arms.dto.response.SarmInterceptResponse;
import edu.virginia.arms.service.InterceptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.concurrent.TimeUnit;

/**
 * SARM v0.3-compliant Intercept Check API (§6).
 *
 * Called by Identity Providers during authentication to obtain a single
 * aggregate action verdict. Returns the verdict-only shape of §6.3/§6.5:
 * {@code {"action", "redirectUrl"?, "message"?}} — it never exposes the AE's
 * internal campaign structure (§1.4).
 *
 * Performance target: p99 < 500ms (§6.4). MUST fail open (§6.4, §11.4).
 * Response caching with TTL up to 60s is RECOMMENDED (§6.4).
 *
 * NOTE: This is the standardized SARM wire endpoint. ARMS's internal,
 * richer intercept endpoint remains at /arms/api/v1/intercept/check for the
 * ARMS UI. Per §11.3 only trusted IdPs may call this endpoint: callers present the bearer
 * token configured as arms.intercept.token, and with none configured every call gets 401.
 */
@Slf4j
@RestController
@RequestMapping("/sarm/v1/Intercept")
@RequiredArgsConstructor
@Tag(name = "SARM Intercept API", description = "SARM v0.3 §6 Intercept Check endpoint")
public class SarmInterceptController {

    private final InterceptService interceptService;

    @Value("${arms.base-url:}")
    private String configuredBaseUrl;

    @Operation(summary = "SARM v0.3 §6 Intercept Check — returns an action verdict")
    @GetMapping(value = "/check", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SarmInterceptResponse> check(
            @RequestParam String subject,
            @RequestParam(required = false) String audience,
            @RequestParam(required = false) String context) {

        long start = System.currentTimeMillis();

        SarmInterceptResponse response;
        try {
            response = interceptService.checkInterceptVerdict(subject, audience, resolveBaseUrl());
        } catch (Exception e) {
            // Defense-in-depth: the service already fails open, but never let an
            // exception escape this endpoint (§6.4, §11.4).
            log.error("SARM intercept check failed for {}: {}. Failing open.", subject, e.getMessage());
            response = SarmInterceptResponse.none();
        }

        long elapsed = System.currentTimeMillis() - start;
        log.debug("SARM intercept check for {} took {}ms (audience: {}) -> {}",
                subject, elapsed, audience, response.getAction());

        // redirect_required must be re-checked every time, or a user who has just finished
        // would be sent back until the cached verdict expired.
        CacheControl cache = SarmInterceptResponse.ACTION_REDIRECT_REQUIRED.equals(response.getAction())
                ? CacheControl.noStore()
                : CacheControl.maxAge(60, TimeUnit.SECONDS).cachePrivate();
        return ResponseEntity.ok()
                .cacheControl(cache)
                .header("X-ARMS-Latency", String.valueOf(elapsed))
                .body(response);
    }

    /**
     * Prefer the configured public base URL; otherwise derive it from the
     * incoming request (scheme://host:port with no path).
     */
    private String resolveBaseUrl() {
        if (configuredBaseUrl != null && !configuredBaseUrl.isBlank()) {
            return configuredBaseUrl;
        }
        try {
            return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        } catch (Exception e) {
            return "";
        }
    }
}

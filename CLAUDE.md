# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

ARMS (Attestation and Recertification Management System) is a NEW implementation of the SARM (System for Attestation and Recertification Management) specification. It's a Spring Boot application designed to manage attestation campaigns, handle certifier decisions, and integrate with identity providers for intercept-based authentication flows.

## Reference Stack

When generating code or making architectural decisions, use this conservative, TAP-native stack:

- **Language**: Java 17 (LTS)
- **Framework**: Spring Boot 3.2.x
- **Build**: Maven
- **Build Type**: Via Dockerfile and "docker build" (No local/non-docker build stages)
- **Database**: PostgreSQL 16
- **ORM**: Spring Data JPA + Hibernate
- **Web**: Spring MVC (server-side templates) OR Spring WebFlux
- **Templates**: Thymeleaf
- **JS layer**: Minimal — plain JS or HTMX for interactivity
- **Auth**: SAML2, OIDC, and local auth
- **Authorization**: Spring Security with custom authentication filter for Shib attributes
- **Background**: Spring @Scheduled + ApplicationEventPublisher for async work
- **HTTP client**: Spring WebClient (preferred) or RestTemplate
- **JSON**: Jackson (Spring default)
- **Container**: Docker, OpenJDK 17 slim base image
- **Orchestration**: Docker Swarm Kit (NOT docker-compose)
- **Logging**: SLF4J + Logback, JSON format for structured logs
- **Testing**: JUnit 5 + Spring Boot Test + Testcontainers

## Data Model

The application implements these core JPA entities:

- **Campaign** — definition of an attestation campaign (type, schedule, certifier strategy, intercept behavior, remediation policy)
- **CampaignRun** — a specific execution of a Campaign. Has a window (start/end), state (`pending`, `active`, `closed`, `archived`)
- **ScopeItem** — one discrete thing needing attestation, scoped to a CampaignRun. Has subject info, resource info, assigned certifier, decision options, context data (JSONB)
- **Decision** — a recorded outcome for a ScopeItem. Has decision value, certifier, timestamp, channel (`web`, `email`, `intercept`, `default_action`), free-text comment
- **CommunicationLog** — every email, notification, or intercept presentation sent regarding a ScopeItem. Auditor-friendly
- **RemediationDispatch** — record of remediation actions sent to source systems, with outcome
- **Connector** — registered source system connector configuration

### Key JPA conventions

- `@Entity` with `@Table` naming `arms_<plural>` (e.g., `arms_scope_items`)
- All entities have UUID primary keys (`@Id @GeneratedValue(strategy = GenerationType.UUID)`)
- `created_at`, `updated_at`, `version` (optimistic locking) on every entity
- `contextData` and similar arbitrary structures as `@JdbcTypeCode(SqlTypes.JSON)` fields backed by PostgreSQL `JSONB`
- Soft delete via `deleted_at` timestamp; never hard delete attestation evidence

### Audit pattern

Use Spring Data Envers OR Hibernate Envers OR a custom `audit_log` table. Every change to ScopeItem, Decision, CommunicationLog, RemediationDispatch should produce an audit record. The single-pane-of-glass value depends on this.

## API Surface

REST conventions follow Grouper Web Services style (resource-noun URLs, JSON request/response, sensible HTTP status codes). All paths under `/arms/api/v1/`.

### Core endpoints

```
GET    /arms/api/v1/campaigns
POST   /arms/api/v1/campaigns
GET    /arms/api/v1/campaigns/{id}
PUT    /arms/api/v1/campaigns/{id}

POST   /arms/api/v1/campaigns/{id}/runs        // start a run
GET    /arms/api/v1/runs/{id}
GET    /arms/api/v1/runs/{id}/scope-items
GET    /arms/api/v1/runs/{id}/decisions
GET    /arms/api/v1/runs/{id}/report

GET    /arms/api/v1/scope-items/{id}
POST   /arms/api/v1/scope-items/{id}/decisions

GET    /arms/api/v1/intercept/check?subject={eppn}&audience={sp_entity_id}

GET    /arms/api/v1/connectors
POST   /arms/api/v1/connectors
GET    /arms/api/v1/connectors/{id}/test
```

### REST conventions

- Always return `application/json`
- Errors as `{"status": 400, "error": "BadRequest", "detail": "..."}`
- Pagination via `?page=0&size=100`
- Filtering via simple query params (`?subjectType=group_membership`); 
- ETag headers on resource GETs for caching

### Intercept Check API

This is the most novel endpoint. See SARM spec §6. Performance target: p99 < 500ms. Must fail-open. Should be cacheable.

```http
GET /arms/api/v1/intercept/check?subject=msmith@virginia.edu&audience=https://finance.virginia.edu

200 OK
{
  "hasPendingItems": true,
  "itemCount": 3,
  "campaigns": [{
    "campaignId": "...",
    "campaignName": "Q3 2026 Group Attestation",
    "behavior": "allow_deferral",
    "audienceRelevant": true,
    "redirectUrl": "https://arms.virginia.edu/attest/intercept/..."
  }]
}
```

### Authorization

- **Certifier** can see and decide on their assigned ScopeItems
- **Campaign manager** can see all items in their campaigns, view reports
- **Auditor** read-only access to all evidence
- **Admin** full access including connector config

Implement via Spring Security `@PreAuthorize` annotations and role mapping from Shib attributes.

## UI Patterns

### Certifier experience (server-rendered Thymeleaf version)

- `/attest` — list of pending items assigned to the authenticated user
- `/attest/{scopeItemId}` — single-item detail + decision form
- `/attest/bulk` — bulk-decide multiple items at once
- `/intercept/{campaignId}` — version of the decide screen with "Continue to original destination" link, used when arriving via Shib intercept

### Admin experience

- `/admin/campaigns` — campaign list, create/edit
- `/admin/campaigns/{id}/runs` — run history, status
- `/admin/runs/{id}/report` — single-pane-of-glass view: all items, decisions, communications, remediations for this run
- `/admin/audit` — searchable evidence log across all campaigns
- `/admin/users` — user list with search/pagination
- `/admin/users/new` — create user form
- `/admin/users/{id}/edit` — edit user form (username read-only, role checkboxes, enabled toggle)
- `/admin/users/{id}/password` — password reset (POST with confirm field)
- `/admin/users/{id}/toggle` — enable/disable (POST)
- `DELETE /admin/users/{id}` — soft delete (AJAX, returns 204)

### UX guidance

- Use Bootstrap or similar simple CSS framework. Don't reach for elaborate design
- All certifier-facing screens should answer three questions immediately: *Who is being attested? To what? What can I do about it?*
- Decision UIs should make the destructive choice (revoke, remove) visually obvious but not pre-selected

## Testing

- **Unit tests**: JUnit 5 + Mockito for service-layer logic
- **Integration tests**: `@SpringBootTest` + Testcontainers (PostgreSQL container). Boots full app, exercises HTTP endpoints
- **Connector tests**: WireMock for stubbing Grouper / midPoint / COmanage HTTP responses
- **End-to-end**: Optional; if generated, use Playwright with the running docker-compose stack

## Architecture Overview

The SARM architecture defines four primary interactions:

1. **Scope Discovery**: Attestation Engine queries Source Systems for items needing attestation via `GET /sarm/v1/ScopeItems`
2. **Decision Notification**: Attestation Engine records certifier decisions, dispatches remediation to Source Systems
3. **Remediation Dispatch**: Triggering downstream actions in source systems
4. **Intercept Check**: Identity Provider queries AE during authentication to determine if user has pending attestations, enabling redirect to complete them

## Common Development Tasks

### Building and running

```bash
# Build with Maven (local dev only — swarm builds inside Docker)
mvn clean package

# Run with Maven (local dev only)
mvn spring-boot:run

# Build Docker image
docker build -t arms:latest .
```

### Running tests

```bash
# Run all tests
mvn test

# Run a specific test class
mvn test -Dtest=ScopeItemServiceTest

# Run integration tests with Testcontainers
mvn test -Dtest=*IntegrationTest

# Run integration tests with Testcontainers (full stack)
mvn spring-boot:test-run
```

### Docker Swarm Deployment (PRODUCTION)

> **CRITICAL:** Always use `redeploy_with_grace.sh` for Swarm deployments. Never run `docker stack deploy` directly after `docker build` — the old container may still be holding ports or DB connections, causing a 500 on startup.

```bash
# The correct way to build and redeploy to Swarm:
./redeploy_with_grace.sh
# This: builds image → removes stack → waits for cleanup → removes volumes → deploys fresh

# Manual equivalent (if script is unavailable):
docker build -t arms:latest .
docker stack rm arms
sleep 25
docker volume rm arms_postgres_data arms_redis_data
sleep 10
docker stack deploy -c docker-compose-swarm.yml arms
```

### Docker Compose (local dev only)

```bash
# Start the full stack (PostgreSQL + app)
docker-compose up -d

# Access the application
# http://localhost:8080/attest
```

## Current Status & Deployment Readiness

> Last updated: 2026-06-11. This section documents the current state so future sessions don't need to re-explore.

### Implementation Summary

| Area | Status | Details |
|------|--------|---------|
| **Java sources** | 67 files, compiles clean | All 8 entities, 9 repos, 8 services, 9 controllers |
| **Thymeleaf templates** | 24 templates | All documented UI routes covered |
| **Dockerfile** | Production-ready | Multi-stage build, JRE runtime, non-root user, HEALTHCHECK, `*.jar` glob |
| **docker-compose.yml** | Local dev ready | PostgreSQL + app, healthcheck, depends_on |
| **docker-compose-swarm.yml** | Ready | Secrets, configs, rolling updates, 3 replicas, overlay network, DB_PORT/DB_NAME |
| **startup.sh** | Ready | Bridges Swarm file-secrets to env vars, includes JVM container flags |
| **redeploy_with_grace.sh** | **REQUIRED** | Use for ALL Swarm deploys — handles stack removal + volume cleanup |
| **Flyway migrations** | Fixed | Single `V1__Create_base_tables.sql` matching JPA entities |
| **Entity mappings** | Fixed | Decision, CommunicationLog, RemediationDispatch extend BaseEntity |
| **Tests** | Zero | `src/test/java/` is empty. Dependencies declared in pom.xml |
| **Logging** | Plain-text | Should be JSON per CLAUDE.md spec |

### Blockers — RESOLVED

1. ~~**Two Flyway migrations both named `V1__`**~~ — Consolidated into single `V1__Create_base_tables.sql`, deleted `V1__initial_schema.sql`. Schema includes ENUM types, triggers, sequences, FK constraints, unique indexes matching JPA entities.
2. ~~**Entity-schema mismatch**~~ — `Decision`, `CommunicationLog`, `RemediationDispatch` now extend `BaseEntity`. `AuditLog` kept standalone (append-only, no soft-delete). Column mappings aligned (e.g., `Decision.campaignId` changed from `String` to `UUID`).
3. ~~**No JVM container flags in startup.sh**~~ — Added `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0` so JVM respects 512MB Swarm memory limit.
4. ~~**Hardcoded JAR version in Dockerfile**~~ — Changed to `COPY --from=build /app/target/*.jar app.jar`.
5. ~~**No `DB_PORT` in swarm compose**~~ — Added `DB_PORT=5432` and `DB_NAME=arms` to ARMS service env vars.
6. ~~**Web controllers use `ArmAuthenticationToken` — causes 500 on form-login pages**~~ — All web controllers (`BulkAttestController`, `CertifierController`, `InterceptController`) declared `ArmAuthenticationToken principal` as a method parameter, but the web UI uses form login which produces `UsernamePasswordAuthenticationToken` with a `UserDetails` principal. Fixed by changing all three controllers to use `Authentication principal` and `principal.getName()` instead of `principal.getEppn()`. See **Auth Principal Pattern** below.
7. ~~**UserService circular dependency**~~ — `UserService` is a `@Configuration` class that defines `PasswordEncoder` as a `@Bean`, but `@RequiredArgsConstructor` created a constructor that injected `PasswordEncoder`, forming a cycle: `UserService → PasswordEncoder → UserService`. Fixed by removing `@RequiredArgsConstructor`, adding `ApplicationContext` as constructor-injected field, and changing `passwordEncoder` to a lazy method (`getPasswordEncoder()`) that calls `applicationContext.getBean(PasswordEncoder.class)`. **Pattern: Any `@Configuration` class that defines `@Bean` methods must never constructor-inject those beans — use lazy resolution via `ApplicationContext.getBean()` or a separate non-`@Configuration` service.**

### Completed Features

- **User Management** — Full CRUD at `/admin/users`: list with search/pagination, create/edit/delete forms, toggle enable/disable, password reset. Controller: `UserController.java`. Service: CRUD methods in `UserService.java`. Templates: `admin/users.html`, `admin/user-form.html`. Security: `/admin/users/**` requires ADMIN role (SecurityConfig). Sidebar nav link added. User entity extends BaseEntity with soft-delete. Roles stored as JSONB `List<UserRole>`. BCrypt password hashing in prod, NoOp in dev.

### Known Stubs / Incomplete Logic

| File | Method | Status |
|------|--------|--------|
| `ConnectorService.querySourceSystem()` | Returns `List.of()` | No real source system integration |
| `ConnectorService.pingSourceSystem()` | Returns "OK" | Stub |
| `BulkAttestController` POST `/attest/bulk` | Redirects with flash message | Doesn't call `CampaignService.bulkAttest()` |
| `DecisionService.recordDecision()` | Overlaps with `CampaignService.recordDecision()` | Duplicate logic |
| **No SAML2/OIDC client config** | Only OAuth2 resource server | `application.yaml` has no `spring.security.oauth2.client` section |
| **No email/notification sending** | `NotificationChannel` enum exists but unused | |
| **No @Scheduled methods** | `@EnableScheduling` present but no scheduled tasks | |

### Missing API Endpoints (per CLAUDE.md spec)

- `GET /arms/api/v1/runs/{id}` — `CampaignService.getRun()` exists but no controller endpoint
- `GET /sarm/v1/ScopeItems` and `POST /sarm/v1/Decisions` — referenced in SecurityConfig but no controller

### Known Code Quality Issues

- `DecisionService` uses `@Autowired` setter injection for `CampaignRunRepository` while all others use constructor injection
- `CampaignRun.runNumber` marked `nullable = false` but DB trigger handles null insertion — fragile
- `DecisionResponse.id` is `String` but `Decision.id` is `UUID` — DTO-entity mismatch
- `SecurityConfig` CORS allows all origins (`"*"`) — hardcoded, not wired from `application.yaml`
- `@PreAuthorize` on `AdminController` class-level conflicts with per-method SecurityConfig rules
- Secrets files contain weak defaults: `db_password.txt` = `arms_dev_2026`, `jwt_secret.txt` = `dev-jwt-secret-change-me-in-production`

### What's NOT Done Yet

- Tests (unit, integration, E2E)
- JSON logging (currently plain-text)
- SAML2 and OIDC client configuration
- Event/Webhook system (SARM spec §7)
- Scheduled tasks (reminders, expirations, cleanup)
- CI/CD pipeline
- Registry push step for multi-node Swarm
- Readiness vs liveness healthcheck separation
- Makefile with deploy/scale/logs targets

### How to Build (docker build only)

```bash
# Build image (Maven runs inside container, no local Java needed)
docker build -t arms:latest .

# Local dev stack
docker-compose up -d

# Swarm deploy (requires `docker swarm init` first)
# ALWAYS use the redeploy script — never raw docker stack deploy after docker build:
./redeploy_with_grace.sh
# Manual equivalent:
# docker stack rm arms && sleep 25 && docker volume rm arms_postgres_data arms_redis_data && sleep 10
# docker stack deploy -c docker-compose-swarm.yml arms
```

## Auth Principal Pattern (CRITICAL)

The app has **two** Spring Security filter chains with **different** principal types:

| Chain | URL Pattern | Auth Method | Principal Type |
|-------|-------------|-------------|----------------|
| Order 1 (API) | `/arms/api/v1/**`, `/sarm/v1/**` | JWT Bearer (OAuth2 resource server) | `JwtAuthenticationToken` (via `ArmAuthenticationConverter`) |
| Order 2 (Web UI) | `/**` (catch-all) | Form login | `UsernamePasswordAuthenticationToken` with `UserDetails` principal |

**Rule: Web UI controllers MUST use `Authentication` (Spring Security's interface), NOT `ArmAuthenticationToken`.**

```java
// WRONG — causes 500 on form-login pages:
@GetMapping("/bulk")
public String showBulkForm(Model model, ArmAuthenticationToken principal) {
    String eppn = principal.getEppn();  // ClassCastException / IllegalStateException
}

// CORRECT — works for both form-login and JWT chains:
@GetMapping("/bulk")
public String showBulkForm(Model model, Authentication principal) {
    String eppn = principal.getName();  // Returns username from UserDetails
}
```

`Authentication.getName()` returns the authenticated username regardless of which chain produced the token. This is the pattern used by all web controllers (`BulkAttestController`, `CertifierController`, `InterceptController`).

**Never inject `ArmAuthenticationToken` into a web controller method parameter.** It only exists for the JWT-based API chain and cannot be resolved by Spring's argument resolver for form-login requests.

## SARM Specification References

Key sections of the SARM spec to reference:

- **§3 Data Model**: ScopeItem, Decision resource schemas
- **§4 Scope Discovery API**: How Source Systems expose attestation scope
- **§5 Decision Notification API**: How AE records decisions
- **§6 Intercept Check API**: Critical for IdP integration
- **§7 Event/Webhook Schema**: Outbound notifications
- **§11 Security Considerations**: AuthN/AuthZ, fail-open requirements

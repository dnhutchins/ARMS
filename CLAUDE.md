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
- **Auth**: SAML2, OIDC, OAuth2 resource server (JWT), and local form-login auth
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

- **BaseEntity** — abstract base with UUID PK, `created_at`, `updated_at`, `version` (optimistic locking), `deleted_at` (soft delete)
- **User** — application user with BCrypt-hashed password, JSONB `List<UserRole>` roles, enabled flag, last login timestamp. Extends BaseEntity.
- **AuditLog** — append-only audit trail (standalone, does NOT extend BaseEntity — no soft delete)
- **Campaign** — definition of an attestation campaign (type, schedule, certifier strategy, intercept behavior, remediation policy). Links to Connector.
- **CampaignRun** — a specific execution of a Campaign. Has a window (start/end), state (`pending`, `active`, `closed`, `archived`), counters for total/pending/decided items
- **ScopeItem** — one discrete thing needing attestation, scoped to a CampaignRun. Has subject info, resource info, assigned certifier, decision options, context data (JSONB)
- **Decision** — a recorded outcome for a ScopeItem. Has decision value, certifier, timestamp, channel (`web`, `email`, `intercept`, `default_action`), free-text comment, idempotency key. Extends BaseEntity.
- **CommunicationLog** — every email, notification, or intercept presentation sent regarding a ScopeItem. Auditor-friendly. Extends BaseEntity.
- **RemediationDispatch** — record of remediation actions sent to source systems, with outcome. Extends BaseEntity.
- **Connector** — registered source system connector configuration (Grouper, midPoint, COmanage, etc.). Has status tracking, JSONB credentials/config. Extends BaseEntity.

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
POST   /arms/api/v1/campaigns/{id}/runs/{runId}/activate  // activate a pending run
POST   /arms/api/v1/campaigns/{id}/runs/{runId}/close     // close a run
GET    /arms/api/v1/runs/{id}                // get run details
GET    /arms/api/v1/runs/{id}/scope-items
GET    /arms/api/v1/runs/{id}/decisions
GET    /arms/api/v1/runs/{id}/report

GET    /arms/api/v1/scope-items/{id}
POST   /arms/api/v1/scope-items/{id}/decisions
GET    /arms/api/v1/scope-items/{id}/decisions

GET    /arms/api/v1/intercept/check?subject={eppn}&audience={sp_entity_id}
GET    /arms/api/v1/intercept/health          // health check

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
- `/attest/intercept/{campaignId}` — version of the decide screen with "Continue to original destination" link, used when arriving via Shib intercept
- `/intercept/list` — list all pending intercept items across active campaigns, grouped by campaign
- `/dashboard` — overview page with stats (active campaigns, pending decisions, overdue items, active connectors, active runs)

### Admin experience

- `/admin/campaigns` — campaign list
- `/admin/campaigns/{id}/runs` — run history, status
- `/admin/runs/{id}/report` — single-pane-of-glass view: all items, decisions, communications, remediations for this run
- `/admin/audit` — searchable evidence log across all campaigns
- `/admin/users` — user list with search/pagination
- `/admin/users/new` — create user form
- `/admin/users/{id}/edit` — edit user form (username read-only, role checkboxes, enabled toggle)
- `/admin/users/{id}/password` — password reset (POST with confirm field)
- `/admin/users/{id}/toggle` — enable/disable (POST)
- `DELETE /admin/users/{id}` — soft delete (AJAX, returns 204)

### Connector management

- `/connectors` — list all connectors
- `/connectors/new` — register new connector (admin only)
- `/connectors/{id}` — edit connector (admin only)
- `DELETE /connectors/{id}` — soft delete (admin only)
- `/admin/connectors` — admin view of connectors

### Campaign management (web)

- `/campaigns` — campaign list (main nav)
- `/campaigns/new` — create campaign form (admin only)
- `/campaigns/{id}` — campaign detail with run history
- `/campaigns/{id}/form` — edit campaign form (admin only)
- `/campaigns/{id}/start-run` — start new run (admin/campaign manager)
- `/campaigns/{id}/runs/{runId}/close` — close run confirmation
- `/campaigns/runs/{id}` — run detail with scope items
- `/campaigns/scope-items/{id}` — scope item detail
- `/campaigns/scope-items/{id}/decision-form` — scope item decision form
- `/campaigns/scope-items/{id}/record-decision` — record decision (POST)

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

The Swarm compose includes **Redis** as a caching layer for the Intercept Check API.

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
| **Java sources** | 70 files, compiles clean | 9 entities + 2 supporting (BaseEntity, BaseEntityListener), 9 repos, 8 services, 17 controllers (4 API + 13 web) |
| **Thymeleaf templates** | 27 templates | All documented UI routes covered |
| **Enum types** | 9 enums | CampaignType, CertifierStrategy, DecisionStatus, DefaultAction, InterceptBehavior, NotificationChannel, SubjectType, UserRole, AuditAction |
| **Dockerfile** | Production-ready | Multi-stage build, JRE runtime, non-root user, HEALTHCHECK, `*.jar` glob |
| **docker-compose.yml** | Local dev ready | PostgreSQL + app, healthcheck, depends_on |
| **docker-compose-swarm.yml** | Ready | Secrets, configs, rolling updates, Redis cache, DB_PORT/DB_NAME |
| **startup.sh** | Ready | Bridges Swarm file-secrets to env vars, includes JVM container flags |
| **redeploy_with_grace.sh** | **REQUIRED** | Use for ALL Swarm deploys — handles stack removal + volume cleanup |
| **Flyway migrations** | 3 migrations | `V1__Create_base_tables.sql`, `V2__Create_users_table.sql`, `V3__Fix_enum_column_types.sql` |
| **Entity mappings** | Fixed | Decision, CommunicationLog, RemediationDispatch, Connector, User extend BaseEntity. AuditLog standalone. |
| **Tests** | Zero | `src/test/java/` is empty. Dependencies declared in pom.xml |
| **Logging** | Plain-text | Should be JSON per CLAUDE.md spec |
| **Caching** | Redis-backed | `CacheService` with TTL-based caching for Intercept Check API. Disabled in dev profile. |

### Blockers — RESOLVED

1. ~~**Two Flyway migrations both named `V1__`**~~ — Consolidated into single `V1__Create_base_tables.sql`, deleted `V1__initial_schema.sql`. Schema includes ENUM types, triggers, sequences, FK constraints, unique indexes matching JPA entities.
2. ~~**Entity-schema mismatch**~~ — `Decision`, `CommunicationLog`, `RemediationDispatch` now extend `BaseEntity`. `AuditLog` kept standalone (append-only, no soft-delete). Column mappings aligned (e.g., `Decision.campaignId` changed from `String` to `UUID`).
3. ~~**No JVM container flags in startup.sh**~~ — Added `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0` so JVM respects 512MB Swarm memory limit.
4. ~~**Hardcoded JAR version in Dockerfile**~~ — Changed to `COPY --from=build /app/target/*.jar app.jar`.
5. ~~**No `DB_PORT` in swarm compose**~~ — Added `DB_PORT=5432` and `DB_NAME=arms` to ARMS service env vars.
6. ~~**Web controllers use `ArmAuthenticationToken` — causes 500 on form-login pages**~~ — All web controllers (`BulkAttestController`, `CertifierController`, `InterceptController`) declared `ArmAuthenticationToken principal` as a method parameter, but the web UI uses form login which produces `UsernamePasswordAuthenticationToken` with a `UserDetails` principal. Fixed by changing all three controllers to use `Authentication principal` and `principal.getName()` instead of `principal.getEppn()`. See **Auth Principal Pattern** below.
7. ~~**UserService circular dependency**~~ — `UserService` is a `@Configuration` class that defines `PasswordEncoder` as a `@Bean`, but `@RequiredArgsConstructor` created a constructor that injected `PasswordEncoder`, forming a cycle: `UserService → PasswordEncoder → UserService`. Fixed by removing `@RequiredArgsConstructor`, adding `ApplicationContext` as constructor-injected field, and changing `passwordEncoder` to a lazy method (`getPasswordEncoder()`) that calls `applicationContext.getBean(PasswordEncoder.class)`. **Pattern: Any `@Configuration` class that defines `@Bean` methods must never constructor-inject those beans — use lazy resolution via `ApplicationContext.getBean()` or a separate non-`@Configuration` service.**

### Completed Features

- **User Management** — Full CRUD at `/admin/users`: list with search/pagination, create/edit/delete forms, toggle enable/disable, password reset. Controller: `UserController.java`. Service: CRUD methods in `UserService.java`. Templates: `admin/users.html`, `admin/user-form.html`. Security: `/admin/users/**` requires ADMIN role (SecurityConfig). Sidebar nav link added. User entity extends BaseEntity with soft-delete. Roles stored as JSONB `List<UserRole>`. BCrypt password hashing in prod, NoOp in dev. Auto-seeds admin user on first prod startup via `CommandLineRunner`.
- **Dashboard** — Overview page at `/dashboard` showing active campaigns, pending decisions, overdue items, connector count, and active runs. Controller: `DashboardController.java`. Template: `dashboard.html`.
- **Intercept List** — Cross-campaign pending items at `/intercept/list`, grouped by campaign. Controller: `InterceptListController.java`. Template: `intercept/list-all.html`.
- **Intercept Decision Screen** — IdP redirect decision page at `/attest/intercept/{campaignId}`. Controller: `InterceptController.java` (web). Template: `intercept/list.html`.
- **Cache Service** — Redis-backed caching for Intercept Check API. `CacheService.java` with TTL-based caching (60s). Disabled in dev profile via autoconfigure exclusion.
- **Intercept Service** — Full intercept check implementation with Redis cache, audience relevance checking, and fail-open behavior. `InterceptService.java`.
- **Connector Management (Web)** — Full CRUD at `/connectors`: list, create, edit, delete. Controller: `ConnectorController.java` (web). Template: `connectors.html`, `connector-form.html`. Admin-only (`@PreAuthorize("hasRole('ADMIN')")`).
- **Campaign Management (Web)** — Full campaign CRUD at `/campaigns`: list, create, edit, detail, start run, close run. Controller: `CampaignController.java` (web). Templates: `campaigns.html`, `campaign-form.html`, `campaign-detail.html`, `run-form.html`, `close-run.html`, `run-detail.html`, `scope-item-detail.html`, `scope-item-decision.html`.
- **Run Detail** — Run detail page at `/campaigns/runs/{id}` with scope item list and pagination. Decision form at `/campaigns/scope-items/{id}/decision-form`.
- **Bulk Attestation** — Bulk decision page at `/campaigns/attest/bulk` with status filter. POST handler calls `CampaignService.bulkAttest()`.
- **Admin Campaign Pages** — Campaign list at `/admin/campaigns`, run history at `/admin/campaigns/{id}/runs`, run report at `/admin/runs/{id}/report`. Controller: `AdminController.java`.
- **Admin Audit Log** — Searchable audit log at `/admin/audit` with entity type, action, actor, date range filters.
- **API Campaign Controller** — Campaign CRUD + run lifecycle at `/arms/api/v1/campaigns`. Includes activate/run/close endpoints.
- **API ScopeItem Controller** — Scope items, decisions, and run report at `/arms/api/v1/scope-items/` and `/arms/api/v1/runs/`. Includes ETag headers.
- **API Intercept Controller** — Intercept check with latency header and health endpoint at `/arms/api/v1/intercept/`.
- **API Connector Controller** — Connector list and test at `/arms/api/v1/connectors`.
- **WebMvcConfig** — UserRole string-to-enum converter for form binding.
- **HiddenHttpMethodFilter** — Enables PUT/DELETE from Thymeleaf forms via `_method` hidden field.

### Known Stubs / Incomplete Logic

| File | Method | Status |
|------|--------|--------|
| `ConnectorService.querySourceSystem()` | Returns `List.of()` | No real source system integration |
| `ConnectorService.pingSourceSystem()` | Returns "OK" | Stub |
| `DecisionService.recordDecision()` | Overlaps with `CampaignService.recordDecision()` | Duplicate logic — both record decisions with slight differences |
| **No SAML2/OIDC client config** | Only OAuth2 resource server (JWT) | `application.yaml` has no `spring.security.oauth2.client` section |
| **No email/notification sending** | `NotificationChannel` enum exists but unused | No actual email infrastructure |
| **No @Scheduled methods** | `@EnableScheduling` present but no scheduled tasks | No reminders, expirations, or cleanup |
| **No SARM spec controllers** | `GET /sarm/v1/ScopeItems` and `POST /sarm/v1/Decisions` | Referenced in SecurityConfig but no controller implements them |

### Missing API Endpoints (per CLAUDE.md spec)

- `GET /sarm/v1/ScopeItems` and `POST /sarm/v1/Decisions` — referenced in SecurityConfig but no controller implements them. `CampaignService.getRun()` exists but is only accessible via the `/arms/api/v1/runs/{runId}/report` endpoint in ScopeItemController.

### Known Code Quality Issues

- `DecisionService` uses `@Autowired` setter injection for `CampaignRunRepository` while all others use constructor injection
- `CampaignRun.runNumber` marked `nullable = false` but DB trigger handles null insertion — fragile
- `DecisionResponse.id` is `String` but `Decision.id` is `UUID` — DTO-entity mismatch
- `SecurityConfig` CORS allows all origins (`"*"`) — hardcoded, not wired from `application.yaml`
- `@PreAuthorize("hasRole('ADMIN') or hasRole('CAMPAIGN_MANAGER') or hasRole('AUDITOR')")` on `AdminController` class-level conflicts with per-method SecurityConfig rules — class-level rule is redundant since all methods have their own `@PreAuthorize`
- Secrets files contain weak defaults: `db_password.txt` = `arms_dev_2026`, `jwt_secret.txt` = `dev-jwt-secret-change-me-in-production`
- `UserService` is a `@Configuration` class — while the circular dependency is fixed, it mixes infrastructure (`UserDetailsService`, `PasswordEncoder`) with business logic (CRUD operations). Consider splitting into `AuthConfig` and `UserService`.
- `CacheService` uses `StringRedisTemplate` but stores JSON strings — should use `RedisTemplate<String, Object>` with a custom serializer for type safety

### What's NOT Done Yet

- Tests (unit, integration, E2E)
- JSON logging (currently plain-text)
- SAML2 and OIDC client configuration (only OAuth2 resource server for JWT)
- Event/Webhook system (SARM spec §7)
- Scheduled tasks (reminders, expirations, cleanup)
- CI/CD pipeline
- Registry push step for multi-node Swarm
- Readiness vs liveness healthcheck separation
- Makefile with deploy/scale/logs targets
- SARM spec `GET /sarm/v1/ScopeItems` and `POST /sarm/v1/Decisions` controllers
- Real source system integration (Grouper, midPoint, COmanage)
- Email/notification infrastructure

### How to Build (docker build only)

```bash
# Build image (Maven runs inside container, no local Java needed)
docker build -t arms:latest .

# Local dev stack (PostgreSQL + app)
docker-compose up -d

# Swarm deploy (requires `docker swarm init` first)
# ALWAYS use the redeploy script — never raw docker stack deploy after docker build:
./redeploy_with_grace.sh
# Manual equivalent:
# docker stack rm arms && sleep 25 && docker volume rm arms_postgres_data arms_redis_data && sleep 10
# docker stack deploy -c docker-compose-swarm.yml arms
# Swarm stack includes: Redis (cache), PostgreSQL, ARMS app (1 replica, 512MB limit)
```

## Auth Principal Pattern (CRITICAL)

The app has **three** Spring Security filter chains with **different** requirements:

| Order | Chain | URL Pattern | Auth Method | Principal Type |
|-------|-------|-------------|-------------|----------------|
| 0 | Health | `/actuator/**` | Permitted (health) / Authenticated (other) | N/A |
| 1 | API | `/arms/api/v1/**`, `/sarm/v1/**` (excl. `/intercept/`) | JWT Bearer (HMAC-SHA256) | `ArmAuthenticationToken` (via `ArmAuthenticationConverter`) |
| 2 | Web UI | `/**` (catch-all) | Form login | `UsernamePasswordAuthenticationToken` with `UserDetails` principal |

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

`Authentication.getName()` returns the authenticated username regardless of which chain produced the token. This is the pattern used by all web controllers (`BulkAttestController`, `CertifierController`, `InterceptController`, `InterceptListController`, `DashboardController`, `UserController`, `CampaignController` (web), `ConnectorController` (web), `AdminController`, `WebController`).

**Never inject `ArmAuthenticationToken` into a web controller method parameter.** It only exists for the JWT-based API chain and cannot be resolved by Spring's argument resolver for form-login requests.

**JWT implementation detail**: The app uses a custom `CustomHmacJwtProcessor` that verifies HMAC-SHA256 signatures (not standard OAuth2 JWKS). The `jwtSecret` is read from `arms.jwt.secret` / `ARMS_JWT_SECRET` env var. The `ArmAuthenticationConverter` extracts roles from `realm_access.roles` (Keycloak-style) in the JWT claims.

## SARM Specification References

Key sections of the SARM spec to reference:

- **§3 Data Model**: ScopeItem, Decision resource schemas
- **§4 Scope Discovery API**: How Source Systems expose attestation scope
- **§5 Decision Notification API**: How AE records decisions
- **§6 Intercept Check API**: Critical for IdP integration
- **§7 Event/Webhook Schema**: Outbound notifications
- **§11 Security Considerations**: AuthN/AuthZ, fail-open requirements

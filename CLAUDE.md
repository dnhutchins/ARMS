# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

ARMS (Attestation and Recertification Management System) is a NEW implementation of the SARM (System for Attestation and Recertification Management) specification. It's a Spring Boot application designed to manage attestation campaigns, handle certifier decisions, and integrate with identity providers for intercept-based authentication flows.

> **Reference specification: `SARM_Specification_Draft_v0.3.txt`** (Working Draft v0.3, June 2026). All SARM section (§) references in this document target v0.3. The older `SARM_Specification_Draft_v0.1.txt` is retained for history only — do not design against it. See the **SARM Specification References** section near the end for the v0.3 wire-model compliance requirements and known gaps.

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

This is the most novel endpoint. See **SARM v0.3 spec §6**. Performance target: p99 < 500ms. Must fail-open. Should be cacheable (TTL up to 60s per §6.4).

**IMPORTANT — v0.3 changed this response shape.** The SARM endpoint is `GET /sarm/v1/Intercept/check` and returns a single **aggregate action verdict**, NOT a list of campaigns. Per the minimal-wire-surface principle (§1.4, §6.3), the IdP MUST NOT receive the AE's internal campaign structure, item counts, or scoping logic — only the verdict, an optional redirect target, and an optional display message. If a user has items across multiple internal campaigns, the AE reconciles them itself (typically returning the most restrictive action).

```http
GET /sarm/v1/Intercept/check?subject=msmith&audience=https://finance.virginia.edu

200 OK
Content-Type: application/json
{
  "action": "redirect_optional",
  "redirectUrl": "https://arms.virginia.edu/attest/intercept/abc",
  "message": "You have access reviews waiting. You can take care of them now, or continue and handle them later."
}
```

Action values (§6.5):
- `none` — no pending items apply; IdP continues transparently, no redirect.
- `redirect_optional` — pending items exist; IdP SHOULD offer redirect but MUST allow auth to continue. `redirectUrl` REQUIRED.
- `redirect_required` — IdP MUST send user to `redirectUrl` before auth completes. `redirectUrl` REQUIRED.

`message` is presentation-only: the IdP MAY display it verbatim, MUST NOT parse it or branch on it, and SHOULD treat it as untrusted display text (escape for context; §11.3). On timeout/error the IdP MUST fail open (treat as `none`; §6.4, §11.4).

> The internal AE convenience endpoint `GET /arms/api/v1/intercept/check` and the `/intercept/list` web page MAY expose richer campaign detail for ARMS's own UI, but the **SARM-facing** `/sarm/v1/Intercept/check` endpoint MUST conform to the verdict-only shape above.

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

> Reference spec: **`SARM_Specification_Draft_v0.3.txt`** (Working Draft v0.3, June 2026). This supersedes v0.1. Section (§) references throughout this document point at v0.3.

The SARM v0.3 architecture defines **three** primary interactions (§2). Remediation is NOT a SARM call in v0.3 — it is performed internally by the Source System and MAY be reported back via an optional event.

1. **Scope Discovery** (§4): Attestation Engine queries Source Systems for items needing attestation via `GET /sarm/v1/ScopeItems` (and single-item `GET /sarm/v1/ScopeItems/{id}`).
2. **Decision Notification** (§5): Attestation Engine pushes certifier decisions to the Source System via `POST /sarm/v1/Decisions`. The SS acts on the decision internally (remediation) and MAY confirm completion via a `remediation.confirmed` event.
3. **Intercept Check** (§6): Identity Provider queries the AE during authentication via `GET /sarm/v1/Intercept/check` to get an action verdict (`none` / `redirect_optional` / `redirect_required`).

Supporting mechanisms:
- **Capability Exchange** (§4.7): OPTIONAL configuration-time handshake `POST /sarm/v1/capabilities`. The SS declares conformance level, async support, conditional-GET support, event vocabulary, and signing; the AE declares only its return channel (presence of which signals async capability) and signing. Conservative defaults apply when skipped.
- **Events/Webhooks** (§7): unidirectional SS→AE. SARM standardizes only the event **envelope**; it defines NO event vocabulary. Consumers MUST ignore unrecognized event types. `type` values like `remediation.confirmed` / `scope.discovered` are conventional/illustrative only.
- **Message Signing** (§11.6): OPTIONAL, negotiated in the capability exchange. Whole-message JWS over an RFC-8785-canonicalized digest, with `iat`/`exp`/`iss`; algorithm is handshake-pinned (never trust the JWS header; reject `alg:none`). SS signs ScopeItems/events, AE signs Decisions.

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
| **Flyway migrations** | migrations through V12 | `V1__Create_base_tables.sql` (consolidated) plus incremental V6–V12; V10 adds `arms_sarm_events` for the §7 event webhook; V12 adds `reported_last_sync` to `arms_scope_items` |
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
| `DecisionService.recordDecision()` | Overlaps with `CampaignService.recordDecision()` | Duplicate logic — both record decisions with slight differences. Both now notify the SARM source via `ConnectorService.dispatchDecision` (§5) **before** persisting locally (notify-first). |
| **No SAML2/OIDC client config** | Only OAuth2 resource server (JWT) | `application.yaml` has no `spring.security.oauth2.client` section |
| **No email/notification sending** | `NotificationChannel` enum exists but unused | No actual email infrastructure |
| `SarmEventService.handleScopeDiscovered()` | Records the §4.6 push signal only | Does not auto-trigger re-discovery; an operator/scheduler must call `ConnectorService.discoverScopeItems` |
| **No @Scheduled methods** | `@EnableScheduling` present but no scheduled tasks | No reminders, expirations, or cleanup |
| **SARM roles** | ARMS is the **Attestation Engine (AE)**, not a Source System | As the AE it CONSUMES `/sarm/v1/ScopeItems` and POSTs to `/sarm/v1/Decisions` on the Source System (client role, via `SarmClient`), and EXPOSES `/sarm/v1/Intercept/check` (§6) plus an event webhook receiver (§7). It does NOT implement ScopeItems/Decisions as *producer* endpoints — that is the Source System's side. |

### SARM v0.3 endpoint status (by ARMS role)

**Exposed by ARMS (server side):**
- **`GET /sarm/v1/Intercept/check`** (§6) — ✅ implemented (`SarmInterceptController` + `InterceptService.checkInterceptVerdict`). Returns the v0.3 verdict shape (`action`/`redirectUrl`/`message`), reconciling to the most restrictive action. Public/fail-open, cacheable. The legacy `/arms/api/v1/intercept/check` (richer campaign shape) remains for the ARMS UI only.
- **`POST /sarm/v1/events` inbound event webhook** (§7) — ✅ implemented (`SarmEventController` + `SarmEventService`). Accepts the event envelope (`SarmEvent` DTO), persists each event to `arms_sarm_events` (migration V10) keyed on the SS-supplied event `id` for at-least-once idempotency (§7.3 — duplicates return `status:"duplicate"`, never reprocessed). Recognizes two *conventional* types: `remediation.confirmed` (correlates by `data.scopeItemId` = opaque source id → local `ScopeItem` → confirms the most recent open `RemediationDispatch`, closing the §5.4 async loop) and `scope.discovered` (records the §4.6 push signal). Unrecognized types are accepted and ignored (§7.2). Errors use the SCIM Error object (§10). Sits behind the JWT-authenticated `/sarm/v1/**` chain; missing `id` → 400. Never fails the webhook on a processing error (records `outcome:error`, still acks).

**Consumed by ARMS (client side, via `SarmClient`):**
- **`GET /sarm/v1/ScopeItems` + `/{id}`** (§4) — ✅ scope discovery (paginated fetch). Single-item conditional GET (`If-None-Match`) not yet used.
- **`POST /sarm/v1/Decisions`** (§5) — ✅ `SarmClient.sendDecision` implemented with 201/200/202/409/400 handling and Decision-`id` idempotency; wire DTO `SarmDecision` carries NO `campaignId`. Wired into the decision-recording flow with a **notify-first** contract: both `CampaignService.recordDecision`/`bulkAttest` and `DecisionService.recordDecision` call `ConnectorService.dispatchDecision(item, decision)` **before** persisting the local `Decision`/`ScopeItem` update. The source system is the system of record for acceptance — the local decision is committed only if the SS confirms (201 recorded / 200 replay / 202 accepted-async, each recorded as a `RemediationDispatch`). On a negative response (409/400/other non-2xx) or transport error, `dispatchDecision` throws `DecisionNotificationException`, the surrounding `@Transactional` rolls back so nothing is persisted, and the error surfaces to the certifier (flash message on web; 409/502 on the API) so they can retry the send. Bulk attestation records each confirmed item and reports the rejected ones (left pending) without rolling back siblings. The wire `scopeItemId` is the opaque SS `sourceId`, not the AE UUID. Web/campaign single-decision paths use a deterministic idempotency key derived from (scopeItem, certifier, decision) so a retry after a lost response is recognised as a replay.
- **`POST /sarm/v1/capabilities`** (§4.7) — ✅ `SarmClient.capabilitiesHandshake`.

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
- Event/Webhook receiver (SARM v0.3 §7) — ✅ implemented at `POST /sarm/v1/events` (envelope-only, at-least-once idempotency, `remediation.confirmed` + `scope.discovered`)
- Scheduled tasks (reminders, expirations, cleanup)
- CI/CD pipeline
- Registry push step for multi-node Swarm
- Readiness vs liveness healthcheck separation
- Makefile with deploy/scale/logs targets
- SARM v0.3 producer/consumer controllers: `GET /sarm/v1/ScopeItems`, `GET /sarm/v1/ScopeItems/{id}`, `POST /sarm/v1/Decisions`, `GET /sarm/v1/Intercept/check`, `POST /sarm/v1/capabilities`
- SARM v0.3 Capability Exchange (§4.7) and optional message signing (§11.6)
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

**Authoritative spec file: `SARM_Specification_Draft_v0.3.txt`** (Working Draft v0.3, June 2026). The older `SARM_Specification_Draft_v0.1.txt` is retained for history only and MUST NOT be used for new work. Key sections of v0.3:

- **§1.4 Minimal Wire Surface**: A SARM message carries only what the receiver must act on. No campaign refs, no subject classification, no internal workflow state on the wire.
- **§3 Data Model**: ScopeItem (§3.3) and Decision (§3.4) resource schemas. Every resource has `schemas`, `id`, `meta` (§3.1–§3.2). Identifiers are opaque (§3.1.1).
- **§4 Discovery API**: `GET /sarm/v1/ScopeItems` (list, SCIM `ListResponse`), `GET /sarm/v1/ScopeItems/{id}` (single, conditional GET via `If-None-Match`), conformance levels (§4.6), and **Capability Exchange** `POST /sarm/v1/capabilities` (§4.7).
- **§5 Decision Notification API**: `POST /sarm/v1/Decisions` (single or SCIM `BulkRequest`). Response codes 201/200/202/409/400 and idempotency keyed on Decision `id` (§5.4). Decision-value validation against declared `decisionOptions` (§5.5).
- **§6 Intercept Check API**: `GET /sarm/v1/Intercept/check` — verdict-only response (`action` + optional `redirectUrl`/`message`), p99 < 500ms, fail-open, cacheable.
- **§7 Event/Webhook Schema**: envelope-only, no vocabulary, unidirectional SS→AE, at-least-once, event `id` as idempotency key.
- **§8 / §11 Security**: all endpoints authenticated + TLS 1.2+; mechanism unspecified (bearer/mTLS by agreement). Fail-open (§11.4), body-authoritative responses (§10), optional message signing (§11.6).

### v0.3 Compliance Notes (wire model vs. internal model)

ARMS's internal JPA entities are richer than the SARM wire model; that is fine, but the **`/sarm/v1/**` endpoints must emit/accept only the v0.3 wire shapes**:

- **Decisions carry NO campaign reference** on the wire (§3.4). `Decision.campaignId` / `DecisionRequest.campaignId` are internal-only and MUST NOT appear in `/sarm/v1/Decisions` payloads.
- **No fixed decision vocabulary.** SARM does not define `approve`/`revoke`/etc. `decisionOptions` is an ordered array of `{value, label}` objects owned per-item by the Source System (§3.3.1). The internal `DecisionStatus` enum is an AE convenience/default only — the SS declares valid values, the AE MUST present only those and MUST NOT submit an undeclared value.
- **No core subject classification.** SARM core has no `subjectType`/`kind` field (§4.4, §9). `ScopeItem.subjectType` is internal; classification on the wire goes in `contextData` or an extension schema.
- **Resources need `schemas` + `meta`** envelopes on the wire (`urn:ietf:params:sarm:schemas:core:1.0:ScopeItem`, etc.). `meta.version` is an HTTP ETag usable for conditional GET.
- **Errors on `/sarm/v1/**` use the SCIM-style Error object** `{schemas:[...Error], status, scimType, detail}` (§10), NOT the ARMS `{status, error, detail}` shape used by `/arms/api/v1/**`.
- **Content-Type** for Scope Discovery responses is `application/scim+json` (§4.3).

### Known v0.3 gaps in the current implementation

ARMS is the **Attestation Engine**, so it consumes the Source System's `/sarm/v1/ScopeItems` and `/sarm/v1/Decisions` (client role) and exposes `/sarm/v1/Intercept/check` + an event webhook. Status:

- ✅ **Intercept Check** (§6) migrated to the v0.3 verdict shape (`SarmInterceptController`, `InterceptService.checkInterceptVerdict`). Reconciles multiple campaigns to the most restrictive action; fail-open; cacheable.
- ✅ **Scope discovery client** (§4) and **capabilities handshake** (§4.7) via `SarmClient`.
- ✅ **Decision notification client** (§5): `SarmClient.sendDecision` + wire DTO `SarmDecision` (no `campaignId`), dispatched from both `CampaignService.recordDecision`/`bulkAttest` and `DecisionService.recordDecision` via `ConnectorService.dispatchDecision`. **Notify-first**: the SS is notified and must confirm (201/200/202) before the local decision is persisted; a negative response or transport error throws `DecisionNotificationException`, rolls back the transaction, and surfaces to the certifier for retry. Confirmed outcome recorded as a `RemediationDispatch`.
- ✅ **Event/webhook receiver** (§7): `POST /sarm/v1/events` (`SarmEventController` + `SarmEventService`, `arms_sarm_events` table via V10). Envelope-only, at-least-once idempotency on event `id`, unrecognized types ignored (§7.2). Handles `remediation.confirmed` (§5.4 async completion → confirms `RemediationDispatch`) and `scope.discovered` (§4.6 push signal, recorded for re-sync).
- ❌ **Message signing** (§11.6) not implemented; `SarmSourceConnector` stores `acceptedEvents`/`conformanceLevel`/handshake fields that align with §4.7.

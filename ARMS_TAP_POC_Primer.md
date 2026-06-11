## The Reference Stack (Conservative TAP-Native)

When in doubt, generate against this. It's the "default" the agent should produce when given no specific variation bias.

```
Language:        Java 17 (LTS)
Framework:       Spring Boot 3.2.x
Build:           Maven
Build Type:      Via Dockerfile and "docker build" (No local/non-docker build stages) 
Database:        PostgreSQL 16
ORM:             Spring Data JPA + Hibernate
Web:             Spring MVC (server-side templates) OR Spring WebFlux
Templates:       Thymeleaf
JS layer:        Minimal — plain JS or HTMX for interactivity
Auth:            SAML2, OIDC, and local auth
Authorization:   Spring Security with custom authentication filter for Shib attributes
Background:      Spring @Scheduled + ApplicationEventPublisher for async work
HTTP client:     Spring WebClient (preferred) or RestTemplate
JSON:            Jackson (Spring default)
Container:       Docker, OpenJDK 17 slim base image
Orchestration:   Docker Swarm Kit (not external docker-compose)
Logging:         SLF4J + Logback, JSON format for structured logs
Testing:         JUnit 5 + Spring Boot Test + Testcontainers
```

## Data Model

Mirrors the SARM draft spec — these JPA entities should be straightforward translations of the JSON schemas in `SARM_Specification_Draft_v0.1.txt`.

### Core entities

- **Campaign** — definition of an attestation campaign (type, schedule, certifier strategy, intercept behavior, remediation policy).
- **CampaignRun** — a specific execution of a Campaign. Has a window (start/end), state (`pending`, `active`, `closed`, `archived`).
- **ScopeItem** — one discrete thing needing attestation, scoped to a CampaignRun. Has subject info, resource info, assigned certifier, decision options, context data (JSONB).
- **Decision** — a recorded outcome for a ScopeItem. Has decision value, certifier, timestamp, channel (`web`, `email`, `intercept`, `default_action`), free-text comment.
- **CommunicationLog** — every email, notification, or intercept presentation sent regarding a ScopeItem. Auditor-friendly.
- **RemediationDispatch** — record of remediation actions sent to source systems, with outcome.
- **Connector** — registered source system connector configuration.

### Key JPA conventions

- `@Entity` with `@Table` naming `arms_<plural>` (e.g., `arms_scope_items`).
- All entities have UUID primary keys (`@Id @GeneratedValue(strategy = GenerationType.UUID)`).
- `created_at`, `updated_at`, `version` (optimistic locking) on every entity.
- `contextData` and similar arbitrary structures as `@JdbcTypeCode(SqlTypes.JSON)` fields backed by PostgreSQL `JSONB`.
- Soft delete via `deleted_at` timestamp; never hard delete attestation evidence.

### Audit pattern

Use Spring Data Envers OR Hibernate Envers OR a custom `audit_log` table. The generated app should pick one consistently. Every change to ScopeItem, Decision, CommunicationLog, RemediationDispatch should produce an audit record. The single-pane-of-glass value depends on this.

---

## API Surface

REST conventions follow Grouper Web Services style (resource-noun URLs, JSON request/response, sensible HTTP status codes). All paths under `/arms/api/v1/`.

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

- Always return `application/json`.
- Errors as `{"status": 400, "error": "BadRequest", "detail": "..."}`.
- Pagination via `?page=0&size=100`.
- Filtering via simple query params (`?subjectType=group_membership`); 
- ETag headers on resource GETs for caching.

### Intercept Check API

This is the most novel endpoint — see SARM spec §6. Performance target: p99 < 500ms. Must fail-open. Should be cacheable.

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

---

### Authorization

- **Certifier** can see and decide on their assigned ScopeItems.
- **Campaign manager** can see all items in their campaigns, view reports.
- **Auditor** read-only access to all evidence.
- **Admin** full access including connector config.

Implement via Spring Security `@PreAuthorize` annotations and role mapping from Shibboleth attributes.

---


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

### UX guidance for the agent

- Use Bootstrap or similar simple CSS framework. Don't reach for elaborate design
- All certifier-facing screens should answer three questions immediately: *Who is being attested? To what? What can I do about it?*
- Decision UIs should make the destructive choice (revoke, remove) visually obvious but not pre-selected.

---

## Testing

- **Unit tests:** JUnit 5 + Mockito for service-layer logic.
- **Integration tests:** `@SpringBootTest` + Testcontainers (PostgreSQL container). Boots full app, exercises HTTP endpoints.
- **Connector tests:** WireMock for stubbing Grouper / midPoint / COmanage HTTP responses.
- **End-to-end:** Optional; if generated, use Playwright with the running docker-compose stack.



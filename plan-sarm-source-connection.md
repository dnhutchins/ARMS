# Plan: SARM Source Connection & Scope Item Retrieval

**Date:** 2026-06-19
**Status:** Draft — awaiting approval

---

## Evaluation of Current Progress

### What's Already Working (solid foundation)

| Component | Status | Notes |
|-----------|--------|-------|
| `SarmClient` | Real, not stub | `capabilitiesHandshake()` and `fetchScopeItems()` both do real HTTP calls |
| `SarmSourceConnector` entity | Complete | All handshake result fields present (`conformanceLevel`, `signingCertificateThumbprint`, `acceptedEvents`) |
| `SarmCapabilitiesResponse` / `SarmScopeItem` DTOs | Complete | Proper `@JsonProperty` annotations, nested classes for `SarmMeta` and `SarmDecisionOption` |
| `ConnectorService.performHandshake()` | Real | Calls SARM client, stores conformance + signing info on connector |
| `ConnectorService.discoverScopeItems()` | Real | Fetches items, maps to `ScopeItem`, persists with campaign-run association |
| `ConnectorService.retrieveScopeItems()` | Real | Fetches items, maps to `ScopeItem`, persists with campaign-only association |
| `mapSarmItemToScopeItem()` | Real | Maps SARM wire format → local entity (subjectId, subjectLabel, resourceId, certifierHint, contextData, decisionOptions) |
| Web `ConnectorController` | Has handshake/discover routes | `/connectors/{id}/handshake`, `/connectors/{id}/discover`, `/connectors/{id}/discover/{runId}/items` |

### What's Broken

| Bug | Location | Impact |
|-----|----------|--------|
| `confirmHandshake` POST passes `code` as `conformanceLevel`, empty list as `events` | `ConnectorController.confirmHandshake` line 253 | Handshake confirmation corrupts connector data; `Integer.valueOf(code)` will throw on non-numeric codes |
| Campaign detail "Discover" button links to non-existent route `/connectors/campaign-discover` | `campaign-detail.html` line 91 | 404 on click |
| Connector form has `run.connectorId` reference (line 145) but `CampaignRun` has no `connectorId` field | `campaign-detail.html` | NPE if a run without connectorId is rendered |
| `Campaign` entity has FK column `sarm_source_connector_id` in DB but **no JPA field** | Entity/schema mismatch | Cannot associate campaign with SARM source at the JPA level |

### What's Incomplete / Misaligned with User Requirements

| Gap | Current | Desired |
|-----|---------|---------|
| **Connector creation form** | Asks for name, description, baseUrl, authMethod, credentials, config, status (7 fields) | Only name + baseUrl; handshake happens automatically on create |
| **Handshake timing** | Manual button on connector list page, separate from creation | Automatic on create — user confirms handshake results, then connector is persisted |
| **Campaign → SARM Source link** | No JPA relationship; campaign form has no connector selector | Campaign has `sarmSourceConnector` field; campaign create/edit forms show connector dropdown |
| **Scope item retrieval flow** | Connector-centric (`/connectors/{id}/discover`) — creates a run automatically | Campaign-centric — button on campaign edit/detail page, items shown in table, user confirms to persist |
| **Review step** | No intermediate review — items are fetched and persisted in one step | Fetch → display in table → user confirms → persist |
| **DecisionOptions mapping** | `decisionOptions` from SARM item not stored on local `ScopeItem` | Store `decisionOptions` JSONB on `ScopeItem` (SARM spec §3.3.1: source system owns the vocabulary) |

---

## Implementation Plan

### Phase 1: Fix Broken Code (blocking everything else)

**1.1 Fix `confirmHandshake` parameter mismatch**
- File: `src/main/java/edu/virginia/arms/controller/web/ConnectorController.java` line 249
- The POST handler takes `@RequestParam String code` but passes it as `conformanceLevel` to the service
- Fix: The service method `confirmHandshake(UUID, String, List<String>)` needs the conformance level and events from the handshake response that was already stored during `performHandshake`
- Approach: Store the `SarmCapabilitiesResponse` in the session or as a transient field on the connector, then use the stored response values in confirmation
- **Simpler approach**: Add a `pendingHandshakeResponse` transient field on `SarmSourceConnector`, set it during `performHandshake`, read it during `confirmHandshake`

**1.2 Fix campaign-detail.html "Discover" button**
- Remove the broken link to `/connectors/campaign-discover`
- Will be replaced by Phase 3's new flow

**1.3 Fix campaign-detail.html `run.connectorId` reference**
- Line 145: `th:href="@{/connectors/{id}/discover/{runId}/items(id=${run.connectorId}..."`
- `CampaignRun` has no `connectorId` field — remove or guard this reference

### Phase 2: Campaign ↔ SARM Source Relationship

**2.1 Add `sarmSourceConnector` field to `Campaign` entity**
- File: `src/main/java/edu/virginia/arms/entity/Campaign.java`
- Add: `@ManyToOne @JoinColumn(name = "sarm_source_connector_id") private SarmSourceConnector sarmSourceConnector;`
- The FK column already exists in `V1__Create_base_tables.sql`

**2.2 Add `sarmSourceConnector` to `CampaignCreateRequest` and `CampaignUpdateRequest`**
- Field: `private UUID sarmSourceConnectorId;` (nullable)

**2.3 Add connector dropdown to campaign create/edit form**
- File: `src/main/resources/templates/campaign-form.html`
- Add after the "Description" field:
  ```html
  <div class="mb-3">
      <label class="form-label" for="sarmSourceConnectorId">SARM Source</label>
      <select class="form-select" id="sarmSourceConnectorId" th:field="*{sarmSourceConnectorId}">
          <option value="">— None —</option>
          <option th:each="c : ${connectors}"
                  th:value="${c.id}"
                  th:text="${c.name} + ' (' + c.baseUrl + ')'"
                  th:selected="${c.id == campaignForm.sarmSourceConnectorId}">
          </option>
      </select>
      <div class="form-text">Source system to retrieve scope items from</div>
  </div>
  ```
- Wire `connectors` list in both `newCampaignForm()` and `editCampaignForm()` in `CampaignController`

**2.4 Wire connector selection in `CampaignService.createCampaign()` and `updateCampaign()`**
- Resolve `UUID` → `SarmSourceConnector` via repository
- Set on campaign entity

**2.5 Display SARM source on campaign detail page**
- File: `src/main/resources/templates/campaign-detail.html`
- Add a row showing the connected SARM source (name + baseUrl) in the first info card

### Phase 3: Campaign-Centric Scope Item Retrieval

**3.1 Add endpoints to `CampaignController`**

```
GET  /campaigns/{id}/retrieve-items     → show retrieval form + results table
POST /campaigns/{id}/retrieve-items     → fetch from SARM source, show results
POST /campaigns/{id}/confirm-items      → persist fetched items to DB
```

**3.2 Add service methods to `ConnectorService`**

```java
// Fetch items but do NOT persist — return as SARM DTOs for review
public List<SarmScopeItem> fetchScopeItemsForReview(UUID connectorId)

// Fetch items for a campaign's connected connector (convenience)
public List<SarmScopeItem> fetchScopeItemsForCampaign(UUID campaignId)

// Persist reviewed items — converts SARM DTOs to ScopeItem entities
@Transactional
public int confirmScopeItems(UUID campaignId, List<SarmScopeItem> items)
```

**3.3 Add review table to campaign-detail.html**

After the "Quick Actions" card, add a scope items section:
- If no items retrieved: show "No scope items retrieved yet. Click 'Retrieve Items' below."
- If items fetched but not confirmed: show table with columns (Subject, Certifier, Resource, Decision Options), "Confirm" and "Discard" buttons
- If items confirmed: show count ("X scope items retrieved and confirmed")

**3.4 Wire up the retrieval flow**

1. User clicks "Retrieve Items" on campaign detail
2. Controller calls `fetchScopeItemsForCampaign(campaignId)` — makes HTTP call to SARM source
3. Results stored in HTTP session (campaign-scoped, keyed by campaignId)
4. Same page re-renders with items table
5. User clicks "Confirm" → items persisted, session cleared, redirect to campaign detail with success message
6. User clicks "Discard" → session cleared, redirect

### Phase 4: Simplify Connector Creation Flow

**4.1 Simplify `connector-form.html`**
- Remove: description, authMethod, credentials, config, status fields
- Keep: name (required), baseUrl (required)
- Change submit button text to "Create & Connect"
- The form will be used specifically for SARM source creation

**4.2 Simplify `ConnectorCreateRequest`**
- Remove: description, authMethod, credentials, config, status
- Keep: name (NotBlank), baseUrl (NotBlank, URL validation)
- OR: Create a new `SarmSourceCreateRequest` with minimal fields and keep `ConnectorCreateRequest` for edit (where all fields are relevant)

**4.3 Rewrite connector creation flow in `ConnectorController`**

```
POST /connectors
  → Create connector entity with status = HANDSHAKING
  → Immediately call connectorService.performHandshake(id)
  → Store handshake response in session
  → Redirect to /connectors/{id}/handshake-result
```

**4.4 Create `connector-handshake-result.html` template**

Show the handshake results:
- Conformance Level (e.g., "Level 2 — Full")
- Supports Async (Yes/No)
- Supports Conditional Get (Yes/No)
- Events: list of event types
- Signing: whether it signs, algorithms, requires peer signatures
- Two buttons: "Confirm & Activate" and "Cancel"

**4.5 Add confirmation endpoint**

```
POST /connectors/{id}/handshake-confirm
  → Read stored handshake response from session
  → Call connectorService.confirmHandshake(id, conformanceLevel, events)
  → Delete connector from DB if cancelled, or activate if confirmed
  → Redirect to /connectors with success message
```

**4.6 Handle handshake failure**

If the handshake call fails (connection refused, invalid response, etc.):
- Show error page with the connector still created but flagged as error
- Offer "Retry Handshake" button
- Or "Cancel and Delete Connector"

### Phase 5: Store DecisionOptions on ScopeItem

**5.1 Add `decisionOptions` JSONB column to `ScopeItem` entity**
- Field: `@JdbcTypeCode(SqlTypes.JSON) private List<Map<String, String>> decisionOptions;`
- Each map has `{"value": ..., "label": ...}` matching SARM spec §3.3.1

**5.2 Create Flyway migration V4**
```sql
ALTER TABLE arms_scope_items ADD COLUMN decision_options JSONB;
```

**5.3 Update `mapSarmItemToScopeItem()`**
- Include `sarmItem.getDecisionOptions()` in the mapping

**5.4 Update decision form to show SARM-declared options**
- Instead of hardcoding `List.of("APPROVE", "REVOKE", ...)` in `CampaignController.scopeItemDecide()`
- Read `decisionOptions` from the `ScopeItem` entity

---

## File Change Summary

| File | Change |
|------|--------|
| `ConnectorController.java` (web) | Fix confirmHandshake params; rewrite create flow; add handshake-result & confirm endpoints |
| `CampaignController.java` | Add retrieve-items endpoints; wire connectors to form views |
| `Campaign.java` | Add `sarmSourceConnector` JPA field |
| `CampaignCreateRequest.java` | Add `sarmSourceConnectorId` field |
| `CampaignUpdateRequest.java` | Add `sarmSourceConnectorId` field |
| `CampaignService.java` | Wire connector selection in create/update; add review/persist methods |
| `ConnectorService.java` | Add `fetchScopeItemsForReview`, `fetchScopeItemsForCampaign`, `confirmScopeItems`; fix `confirmHandshake` to use stored response |
| `connector-form.html` | Simplify to name + baseUrl only |
| `campaign-form.html` | Add SARM source connector dropdown |
| `campaign-detail.html` | Add SARM source display; replace Discover button with Retrieve Items flow; add scope items table |
| `connector-handshake-result.html` | NEW — display handshake results for confirmation |
| `ScopeItem.java` | Add `decisionOptions` JSONB field |
| `V4__Add_decision_options.sql` | NEW — migration |
| `SarmClient.java` | (optional) Add timeout config, auth interceptor wiring |

---

## Risk Assessment

| Risk | Mitigation |
|------|-----------|
| Handshake timeout hangs the create request | Add `RestTemplate` timeout (e.g., 10s connect, 30s read) |
| Large scope item lists overwhelm the session | Paginate in `SarmClient.fetchScopeItems()`; store on server-side (Redis or temp table) for large sets |
| Session-based review state is lost on server restart | For now, session is fine; later migrate to DB-backed review state |
| DecisionOptions change the ScopeItem entity shape | Migration is additive (new column); existing items get null, which is handled gracefully |
| Simplified connector form removes useful fields (authMethod, credentials) | These can be edited later via the edit form which keeps all fields |

---

## Out of Scope (for this phase)

- Auth wiring in `SarmClient` (authMethod/credentials → HTTP headers)
- Decision submission back to SARM source (`POST /sarm/v1/Decisions`)
- Async event webhook handling
- Message signing (SARM spec §11.6)
- Pagination for scope item retrieval
- Rate limiting / circuit breaker
- Tests

---

## SARM Spec Alignment

| Requirement | Spec Section | Implementation |
|-------------|-------------|----------------|
| Capability Exchange handshake | §4.7 | `SarmClient.capabilitiesHandshake()` — POST to `/sarm/v1/capabilities` |
| Scope Discovery API | §4.3 | `SarmClient.fetchScopeItems()` — GET with `startIndex`/`count` |
| ScopeItem resource model | §3.3 | `SarmScopeItem` DTO maps all required + optional fields |
| decisionOptions (source-owned vocabulary) | §3.3.1 | Stored on `ScopeItem`; AE must present only declared options |
| Identifier opacity | §3.1.1 | All IDs treated as opaque strings |
| SCIM-style filtering | §4.4 | Query params passed through (filter not yet used) |
| ETag / conditional GET | §4.5 | `supportsConditionalGet` stored in handshake; not yet implemented |
| Error handling | §10 | SARM Error objects not yet parsed from error responses |

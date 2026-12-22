# Issue drafts for `UVA-IAM/SARM`

Ready to file. Each was checked on 2026-12-22 against commit `974a859`, in the code and, where marked "live", against the running bridge from `demo/docker-compose.yml`. None has been filed.

Bridge issues 1 and 2 block anyone else from testing an Attestation Engine against the bridge, so file those first.

## Bridge (`SARM_Bridge_Toolkit/sarm-ss-bridge`)

### 1. The bridge rejects a conformant Decision that carries `meta`

`app/models.py` declares `Meta` with snake_case fields (`resource_type`, `last_modified`). The spec's §3.2 names are `resourceType` and `lastModified`.

Live: `POST /sarm/v1/Decisions` with `"meta": {"resourceType": "Decision", ...}` returns 400:

```
Decision is malformed: 1 validation error for Decision
meta.resource_type
  Field required
```

The same model serializes ScopeItems, so they go out with `resource_type` too and are non-conformant.

Fix: give `Meta` camelCase aliases (`alias_generator=to_camel`, `populate_by_name=True`) and serialize by alias.

Effect on ARMS: it omits `meta` from Decisions, against §3.1, to get past this.

### 2. A 202 is never followed by a completion event

With `SARM_DECISIONS_SYNC_MODE=async` the bridge answers 202 and stores the AE's `returnChannel`, but nothing ever sends to it. The app has no HTTP client at all (no `httpx`, `requests` or `urllib` use under `app/`). An AE that honours §5.4 waits forever.

Fix: after the decision is applied, POST a `remediation.confirmed` event to the stored return channel, with the Decision id in `data`, and retry on failure (§7.3 is at-least-once).

Effect on ARMS: `demo/completion_relay.py` stands in for the missing sender.

### 3. Errors are not SARM Error bodies

Live: `GET /sarm/v1/ScopeItems/does-not-exist` returns

```json
{"detail": {"schemas": ["urn:ietf:params:sarm:api:messages:1.0:Error"], "status": "404", "scimType": "noSuchScopeItem", "detail": "..."}}
```

The Error object is nested under FastAPI's `detail`. §10 makes the body authoritative, so a client looking for `schemas` at the top level sees a non-SARM answer.

Fix: an exception handler that returns the Error object as the whole body, with `Content-Type: application/scim+json`.

### 4. `meta.location` drops the port and the path

`app/discovery.py`:

```python
def _get_base_url(request):
    return f"{request.url.scheme}://{request.url.hostname}"
```

A bridge at `http://host:8090` emits `http://host/ScopeItems/{id}`: no port, no `/sarm/v1`. The location cannot be dereferenced.

Fix: build it from `request.base_url` plus the router prefix, or from a configured public URL (needed behind a proxy anyway).

### 5. No authentication

Live: `GET /sarm/v1/ScopeItems` and `POST /sarm/v1/Decisions` answer without any `Authorization` header. §11.1 requires every endpoint to be authenticated. `SARM_BEARER_TOKEN` exists in `app/config.py` but is not enforced.

Fix: require the bearer token when one is configured, and say in the README that running without one is for local testing only.

## Schemas (`SARM_Bridge_Toolkit/sarm-spec/schema`)

### 6. `error.schema.json` does not allow `noSuchScopeItem`

§4.5 requires `scimType: "noSuchScopeItem"` for an item that is not in scope, and the bridge sends it. The schema's `scimType` enum does not list it, so the spec's own required error fails validation.

### 7. `decision.schema.json` does not require `id` or `meta`

`required` is `["schemas", "scopeItemId", "decision", "certifierId", "decidedAt"]`.

- `id` is missing, although §5.4 keys idempotency on it. A Decision without one cannot be retried safely.
- `meta` is missing, although §3.1 says every resource has it.

Either the schema or the text should change, so they agree.

## Specification

### 8. §6 has no way back to the IdP

The Intercept Check gives the AE a `subject` and an `audience`, and the AE answers with a `redirectUrl`. Nothing carries a return URL to the AE. Appendix B step 4 ("AE redirects back to IdP") cannot be implemented as written.

Suggest: a `returnUrl` query parameter the IdP may send, which the AE appends to or encodes in `redirectUrl`, with a rule on validating it (it is an open-redirect risk otherwise).

### 9. §7 does not say where a completion carries its Decision id

An AE has to match a completion event to the Decision it sent. The envelope standardizes `id`, `type`, `occurredAt`, `source` and `data`, but nothing inside `data`. ARMS reads `data.decisionId`, then `data.scopeItemId`; another AE will guess differently.

Suggest: even without an event vocabulary, reserve `data.decisionId` for any event that reports on a Decision.

### 10. §4.7 leaves `returnChannel` without a shape

Two independent implementations cannot interoperate on it. ARMS sends:

```json
{"type": "webhook", "url": "https://arms.example/sarm/v1/events", "authorization": {"scheme": "Bearer", "token": "..."}}
```

Suggest: standardize at least `url` and how the Source System authenticates to it.

### 11. §5.4: which fields make a retry "the same" Decision?

A retry must reuse the Decision id, and §5.4(a) allows 409 when the body differs from the stored one. `decidedAt` naturally differs if the AE rebuilds the request. Say which fields are compared (suggest `scopeItemId`, `decision`, `certifierId`), or require the AE to resend the stored body byte for byte.

### 12. Two different texts are both "Working Draft v0.3"

The copy in `dnhutchins/ARMS` and the one in this repository differ (29 diff lines), mainly in §5.3 and §5.4, under the same version and date. Bump the version or date on every change, and keep one canonical copy.

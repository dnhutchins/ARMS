# Handoff: SARM v0.3 round-trip

Branch `poc/sarm-v0.3-roundtrip`, prepared 2026-12-21.

**Nothing on this branch has been compiled.** It was written where Maven Central was blocked. Treat the code as reviewed but unbuilt, and start at step 1.

## Goal

ARMS completes a full attestation cycle against the bridge in `UVA-IAM/SARM`: capability exchange, scope discovery, run, intercept, certifier decision, decision notification, asynchronous completion.

Done means all three pass:

1. `mvn test`
2. `demo/round_trip.py` against a fresh `demo/docker-compose.yml` stack
3. A person can log in as `dhutchins`, decide one item at `/attest`, and find it in `/admin/audit`

## Steps

1. **Compile.** `mvn -DskipTests package`, or `docker build -t arms:latest .`. Fix what breaks.
2. **Test.** `mvn test`. The integration test needs Docker for Testcontainers.
3. **Demo.**
   ```bash
   git clone https://github.com/UVA-IAM/SARM ../SARM
   cd demo && docker compose up --build -d && python3 round_trip.py
   ```
   Reset with `docker compose down -v`. The bridge never re-lists a decided item.
4. **Look at the pages** as a certifier and as an admin.
5. Update the "not compiled" notes here and in `CLAUDE.md`.

### Where to look first if something fails

| Area | Why it is a risk |
|---|---|
| Startup, `ddl-auto: validate` in dev | Newly strict. Entity columns were compared with the migrated schema by script (188 columns, no mismatches), but Hibernate has not checked them. |
| `ScopeItemRepository.PENDING_FOR_CERTIFIER` | New JPQL with `EXISTS`, plus an explicit count query. |
| `SecurityConfig` | Five filter chains now. CSRF is on for the web UI, so every POST form needs `th:action`. |
| `layout.html` | New `sec:authorize` attributes, and logout is now a POST form. |
| `staffPagesRender` test | Opens every staff page. Some of these templates may have been broken before this branch. |
| `th:onsubmit` in `run-review.html`, `campaign-detail.html`, `campaign-retrieve-items.html` | Thymeleaf restricts string expressions in event handlers. Not changed here. |

## What was checked without a build

- V1 to V13 apply cleanly on PostgreSQL 16, and V13 also over realistic older rows.
- All Java files parse. Every unresolved symbol belongs to a library, none to this project.
- Edited templates are well-formed; YAML and Compose files load.
- The JSON shape ARMS sends for a decision was posted to the real bridge: 202, then 200 on replay, then 409 for a second decision.
- `demo/completion_relay.py` delivered a real bridge decision to a stub receiver with the right token.

## What changed, and why

### The round-trip did not close

| Problem | Fix |
|---|---|
| Certifiers never saw their items: the source says `user:dhutchins`, ARMS compared it to the login `dhutchins`. | `arms_users.sarm_identifier`, set on the user form and read through `CertifierIdentityService`. Never derived, because the ids are opaque (§3.1.1). |
| Intercept matched the person under review instead of the certifier, counted decided items, and ignored the run's setting. | `InterceptService` rewritten on the same query as the certifier's list. |
| The same answer in a later cycle was taken for a replay: reported as saved, never recorded. | The Decision id now includes how many decisions the item already has. Retries still reuse it. |
| Bulk attest could not work: a missing `campaignId`, and no `certifierId`. | One bulk page, grouped by `resourceId` and options; each item is its own decision. |
| No return channel was declared, so async was never offered. | Declared when `arms.base-url` is set, with a token per source. |
| A decision without a comment failed after the source had accepted it (`Map.of` with a null). | Fixed; all decisions go through `DecisionService`. |
| A source that caps page size lost its later pages, and the missing items were then removed. | Paging follows `totalResults`; a partial or non-SARM answer is refused. |
| Two campaigns on one source took each other's items. | Item ids are unique per campaign, not globally. |
| A fast source could confirm before ARMS committed, and the event was dropped. | Such events are kept as `unmatched` and retried every 30 s. |
| Connector status was stored as `0`, `1` or `2` in a text column. | `@Enumerated(STRING)`; V13 repairs existing rows. |

### Security

- Only the assigned certifier can decide. An admin can too, recorded in their own name with `delegatedFrom`.
- `certifierId` comes from the login, never from the request.
- API responses no longer include stored secrets such as source bearer tokens.
- The Intercept Check needs `arms.intercept.token`. With none set it answers 401 and IdPs fail open.
- Events need the token issued to that source, which also identifies the sender.
- CSRF is on for the web UI. Campaign and connector pages are staff only. Auditors can reach the audit log.

### Behavior to know about

- A run activates only if the campaign has pending items and no other active run.
- Items show up for certifiers only while a run is active.
- ARMS refuses a source that requires signed messages; signing (§11.6) is not implemented.
- A 2xx without a SARM body does not count as confirmation (§10).
- The REST decision body no longer accepts `certifierId`, `campaignId` or `delegatedFrom`; they are ignored.
- **Swarm needs two new settings:** `ARMS_BASE_URL`, and the `intercept_token` secret.

## Left out of the POC

1. SAML/OIDC login. Local accounts only.
2. Email, reminders, and applying a run's default action at close.
3. Certifier strategies other than the source's hint. The run form offers them but nothing reads them.
4. Per-source certifier identifiers. One identifier per user for now.
5. Automatic re-sync on `scope.discovered`.
6. Message signing.
7. The email, certifier and auth connector "Test" buttons still always succeed.
8. Returning to the IdP after an intercept (see spec item 1 below).

## Decisions for David

- **`redeploy_with_grace.sh` deletes the database volume on every deploy**, although its comment says the data is kept. For a system that holds attestation evidence that should be opt-in. Not changed.
- **`secrets/*.txt` is committed to a public repository.** If any of those values were used outside a laptop, rotate them.
- Connector names stay taken after deletion (unique index over soft-deleted rows).

## Findings for the SARM repository

Spec:

1. §6 has no way back. The AE gets no return URL, so Appendix B step 4 ("AE redirects back to IdP") cannot be implemented as written.
2. §7 does not say where in `data` a completion carries its Decision id. ARMS reads `data.decisionId`, then `data.scopeItemId`.
3. §4.7 leaves the shape of `returnChannel` open, so two implementations cannot interoperate on it. ARMS sends `{type, url, authorization: {scheme, token}}`.
4. A retry must reuse the Decision id, but §5.4(a) allows 409 when the body differs, and `decidedAt` naturally differs on a retry. Say which fields count.
5. The two repositories hold different texts both labelled v0.3. The ARMS copy has newer §5.3 and §5.4 rules.
6. `error.schema.json` does not list `noSuchScopeItem`, which §4.5 requires.
7. §3.1 requires `meta` on every resource; `decision.schema.json` makes it optional.

Bridge:

1. It answers 202 but has no code to send the completion event. `demo/completion_relay.py` stands in.
2. `meta` is snake_case (`resource_type`), so it emits non-conformant items and **rejects a conformant Decision with 400**.
3. Errors are nested under `detail`, so they are not SARM Error bodies (§10).
4. `meta.location` drops the port and the `/sarm/v1` path.
5. It serves scope and accepts decisions without authentication (§11.1).

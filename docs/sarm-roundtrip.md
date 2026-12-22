# SARM v0.3 round-trip

Branch `poc/sarm-v0.3-roundtrip`. ARMS completes a full attestation cycle against the bridge in `UVA-IAM/SARM`: capability exchange, scope discovery, run, intercept, certifier decision, decision notification, and asynchronous completion.

## Status (2026-12-21)

| Check | Result |
|---|---|
| `mvn test` | 41 tests pass: unit tests plus `SarmRoundTripIntegrationTest` (Testcontainers + WireMock). Needs Docker. |
| `demo/round_trip.py` | Passes against a fresh `demo/docker-compose.yml` stack. 12 of 12 items decided, all confirmed by the source. |
| Manual check (log in as `dhutchins`, decide at `/attest`, find it in `/admin/audit`) | Not done yet |

## Running the demo

```bash
git clone https://github.com/UVA-IAM/SARM ../SARM     # once
cd demo && docker compose up --build -d && python3 round_trip.py
docker compose down -v                                  # reset before a second run
```

The bridge never re-lists a decided item, so the script only passes on a fresh stack. Port 8080 must be free. Demo passwords: `demo-password` for certifiers, admin/admin.

## Behavior to know about

- A run activates only if the campaign has pending items and no other active run.
- Certifiers see items only while a run is active.
- Only the assigned certifier can decide. An admin can too, recorded in their own name with `delegatedFrom`. `certifierId` always comes from the login, never from the request.
- A user's certifier identifier is their `sarmIdentifier`, or their username when that is empty. No two live users may resolve to the same identifier.
- Scope discovery refuses a partial, overlapping or non-SARM answer, because scope drives removal. An item the source lists but sends malformed is kept as it is: neither updated nor removed.
- A 2xx without a SARM body does not count as confirmation (§10).
- An event that cannot be stored gets a 400 (too long) or a 500 (so the source redelivers). Only a true duplicate gets 200 "duplicate".
- Unmatched completion events are retried every 30 s for a day, all of them, not just the oldest.
- ARMS refuses a source that requires signed messages; signing (§11.6) is not implemented.
- The REST decision body ignores `certifierId`, `campaignId` and `delegatedFrom`.
- **Swarm needs two settings:** `ARMS_BASE_URL`, and the `intercept_token` secret.

## Migrations

- **V13** adds the round-trip columns.
- **V14** backfills them for rows written before V13:
  - each legacy decision is assigned to its run (the latest run of its campaign that had started when the decision was made);
  - each legacy dispatch gets its wire Decision id, which is the decision's `idempotency_key`.
- A dispatch that V14 cannot match is still confirmed by a completion event that names its ScopeItem id. That fallback applies only to dispatches with no wire id.

## Left out of the POC

1. SAML/OIDC login. Local accounts only.
2. Email, reminders, and applying a run's default action at close.
3. Certifier strategies other than the source's hint. The run form offers them, but nothing reads them.
4. Per-source certifier identifiers. One identifier per user for now.
5. Automatic re-sync on `scope.discovered`.
6. Message signing.
7. The email, certifier and auth connector "Test" buttons always succeed.
8. Returning to the IdP after an intercept (see spec finding 1).

## Open decisions

- **`redeploy_with_grace.sh` deletes the database volume on every deploy**, although its comment says the data is kept. For a system that holds attestation evidence, that should be opt-in.
- **`secrets/*.txt` is committed to a public repository**, including a guessable `intercept_token`. Rotate anything used outside a laptop, and stop committing these files.
- Connector names stay taken after deletion (the unique index covers soft-deleted rows).

## Findings for the SARM repository

Spec:

1. §6 has no way back. The AE gets no return URL, so Appendix B step 4 ("AE redirects back to IdP") cannot be implemented as written.
2. §7 does not say where in `data` a completion carries its Decision id. ARMS reads `data.decisionId`, then `data.scopeItemId`.
3. §4.7 leaves the shape of `returnChannel` open, so two implementations cannot interoperate on it. ARMS sends `{type, url, authorization: {scheme, token}}`.
4. A retry must reuse the Decision id, but §5.4(a) allows 409 when the body differs, and `decidedAt` naturally differs on a retry. The spec should say which fields count.
5. The two repositories hold different texts, both labelled v0.3. The ARMS copy has newer §5.3 and §5.4 rules.
6. `error.schema.json` does not list `noSuchScopeItem`, which §4.5 requires.
7. §3.1 requires `meta` on every resource; `decision.schema.json` makes it optional.

Bridge:

1. It answers 202 but has no code to send the completion event. `demo/completion_relay.py` stands in.
2. `meta` is snake_case (`resource_type`), so it emits non-conformant items and **rejects a conformant Decision with 400**.
3. Errors are nested under `detail`, so they are not SARM Error bodies (§10).
4. `meta.location` drops the port and the `/sarm/v1` path.
5. It serves scope and accepts decisions without authentication (§11.1).

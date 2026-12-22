# SARM v0.3 round-trip

ARMS completes a full attestation cycle against the bridge in `UVA-IAM/SARM`: capability exchange, scope discovery, run, intercept, certifier decision, decision notification, and asynchronous completion.

## Status (2026-12-22)

| Check | Result |
|---|---|
| `mvn test` | 46 tests pass: unit tests plus `SarmRoundTripIntegrationTest` (Testcontainers + WireMock). Needs Docker. |
| `demo/round_trip.py` | Passes against a fresh `demo/docker-compose.yml` stack. 12 of 12 items decided, all confirmed by the source. |
| Decisions appear in `/admin/audit` | Checked by `round_trip.py` for every certifier |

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
3. Certifier strategies other than the source's hint. The run form no longer offers them.
4. Per-source certifier identifiers. One identifier per user for now.
5. Automatic re-sync on `scope.discovered`.
6. Message signing.
7. Authenticated connector tests. The email, certifier and auth connector "Test" buttons check reachability only.
8. Returning to the IdP after an intercept (see spec finding 1).

## Open decisions

- **Rotate the old secrets.** `secrets/*.txt` is no longer in git and deployments generate their own, but the old values are still in the repository's history. Rotate anything that was deployed with them.
- Connector names stay taken after deletion (the unique index covers soft-deleted rows).

## Findings for the SARM repository

Twelve findings (five bridge bugs, two schema gaps, five spec questions) are written up as ready-to-file issues in [`sarm-upstream-issues.md`](sarm-upstream-issues.md), each with evidence. The two that shape ARMS today:

- The bridge rejects a conformant Decision that carries `meta`, so ARMS omits `meta` from Decisions.
- The bridge answers 202 but never sends the completion event, so `demo/completion_relay.py` stands in.

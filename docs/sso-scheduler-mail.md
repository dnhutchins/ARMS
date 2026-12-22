# Single sign-on, the run scheduler, and campaign mail

How these three work, how to set them up, and what they do not do yet.

## Single sign-on (SAML 2.0 and OIDC)

Each active **auth source connector** (`/connectors` → New → Authentication Source) becomes a
"Sign in with …" button on the login page. The local username-and-password form stays, so
an administrator can still get in when a provider is down.

### Setting one up

1. Create the connector. Choose OIDC or SAML2 and give the button a label.
   - **OIDC**: issuer URL, client id, client secret. ARMS reads the rest from the issuer's
     discovery document.
   - **SAML**: the identity provider's metadata URL, or the metadata XML pasted in. For
     federation metadata with many providers, also give the provider's entity id.
2. Save. The edit page then shows what to register at the identity provider:
   - OIDC redirect URI: `{base}/login/oauth2/code/{connector id}`
   - SAML entity id and metadata: `{base}/saml2/service-provider-metadata/{connector id}`
   - SAML assertion consumer service: `{base}/login/saml2/sso/{connector id}`
3. Register ARMS there, then use the button.

`{base}` is taken from the request. Behind a TLS-terminating proxy set
`ARMS_FORWARD_HEADERS=framework`, or the addresses will say `http://` and the internal host.
Do not set it when browsers reach ARMS directly: the headers would be the client's to forge.

### Who gets in, and as whom

| Situation | Result |
|---|---|
| No ARMS account with that username | One is created with the connector's default roles, unless "create accounts" is off |
| Account exists and belongs to this provider | Signed in |
| Local account, not an administrator | Linked to this provider at this sign-in |
| Local **administrator** account | Refused. Link it by hand on the user's edit page ("Signs in through") |
| Account belongs to another provider | Refused |
| Account disabled, or deleted | Refused. Deleting someone keeps them out whatever the provider says |

The username is the configured attribute or claim. Without one it is `preferred_username`
(falling back to `sub`) for OIDC and the NameID for SAML. If an attribute is configured and
the provider does not send it, the sign-in is refused; ARMS does not fall back to another
name. Choose an attribute the person cannot edit themselves.

**Roles.** With a roles attribute set, the provider decides: roles are the connector's
defaults plus whatever the mapping (`value = ROLE`, one per line) grants, recomputed at
every sign-in, so losing a group there removes the role here. Without one, roles are whatever
an administrator set on the user.

**Certifier identifier.** Set once, when the account is created, from an attribute or a
template such as `user:{username}`. Afterwards it is the administrator's to change. If the
value is already another user's, the new account gets a placeholder and a warning is logged.

### The SAML key pair

`init_secrets.sh` creates `secrets/saml_sp_key.txt` and `secrets/saml_sp_cert.txt` (a
self-signed certificate, valid ten years). With them ARMS signs its sign-in requests and can
decrypt assertions. Identity providers hold the certificate, so replacing the pair means
registering ARMS again with each of them. Without a key pair, requests are unsigned and
providers must not encrypt.

### Not done

- Single logout. Signing out ends the ARMS session only.
- Client secrets and SMTP passwords are stored in the database in clear text, as before.
- One certifier identifier per person, shared by all source systems.
- OpenSAML is not on Maven Central; the build takes it from the Shibboleth repository.

## The run scheduler

Once a minute (`arms.scheduler.interval-ms`), one replica at a time (ShedLock, table
`shedlock`), ARMS does this for runs marked "Open and close this run on those dates":

| When | What |
|---|---|
| Start date arrives, run is pending | Reads the scope from the source system, then opens the run |
| Run is open, no launch notice yet | Mails each certifier who has pending items |
| Reminder interval has passed | Mails those who still have pending items, up to the number of reminders |
| The day after the end date | Records the default decision where one is set, closes the run, mails campaign managers a summary |

Launch notices and reminders go out for every open run, including ones opened by hand.

Dates are read in `ARMS_TIMEZONE` (for example `America/New_York`); blank means the
server's zone, which is UTC in the container image. The end date is the last full day.

**Default decision.** Chosen per run from the answers the source system offers; there is no
ARMS vocabulary. At close it is recorded only on items that offer that answer, sent to the
source system like any decision, with certifier `arms-system` and channel `default_action`.
If the source system refuses, the run stays open and is retried each pass for 24 hours
(`arms.scheduler.close-retry-hours`), then closes with the failures counted in the summary.

A run that cannot be opened (source unreachable, nothing in scope, another run still open)
stays pending and is tried again every pass. The reason is logged once, not every minute.

`ARMS_SCHEDULER_ENABLED=false` turns all of this off.

## Campaign mail

A campaign sends mail when it has an active **email connector** (host, port, sender, optional
username and password, "Require STARTTLS"). One message per certifier per occasion, listing
how many items wait and by when, with a link to `/attest`. Links need `ARMS_BASE_URL`.

Every message is recorded and shown on the run page and the run report: `sent`, `failed`
(with the mail server's answer), or `skipped` (no ARMS user answers to that certifier
identifier, or the user has no email address).

If the mail server accepts nothing at all, the launch notice or reminder is still owed and
is tried again after an hour (`arms.scheduler.mail-retry-minutes`). One bad address among
good ones is recorded as failed and not retried.

### Not done

- Decisions by email (signed links). Mail only points to the web pages.
- Editable templates; the two templates are `templates/mail/*.html`.
- Escalation to a certifier's manager, delegation, out-of-office handling.
- Bounce handling. "Sent" means the mail server accepted the message.

## Trying it

```bash
cd demo && docker compose up --build -d
python3 schedule_check.py              # scheduler opens a run, mail arrives in Mailpit (http://localhost:8025)
python3 round_trip.py                  # the SARM round trip
docker compose run --rm sso-check      # OIDC and SAML sign-in against Keycloak (http://localhost:8081)
```

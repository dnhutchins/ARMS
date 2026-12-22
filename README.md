# ARMS — Attestation & Recertification Management System

University of Virginia — Attestation & Recertification Management System

ARMS is a Java 17 Spring Boot 3.2 application that manages attestation campaigns across identity connectors.
It automates the workflow of creating campaign runs, assigning certifiers, collecting decisions, and producing audit trails.

## Tech Stack

- **Java 17** (LTS) with **Spring Boot 3.2.x** (MVC + REST)
- **Spring Data JPA** with **PostgreSQL 16**
- **Spring Security** with form-login (web UI) + HMAC-SHA256 JWT (API)
- **Thymeleaf** for HTML templates (27 templates)
- **Lombok** to reduce boilerplate
- **Redis** for caching (Intercept Check API, disabled in dev)
- **Flyway** for database migrations
- **Docker / Docker Swarm** for containerized deployment
- **Maven** for build management

## Prerequisites

- Java 17 (Eclipse Temurin recommended)
- Maven 3.9+
- PostgreSQL 16
- Docker & Docker Compose (for local dev)
- Docker Swarm (for production deployment)

## Quick Start

### Using Docker Compose (recommended)

```bash
# Start the stack
docker compose up -d

# Check logs
docker compose logs -f arms

# Stop the stack
docker compose down
```

### Running locally

```bash
# 1. Create a PostgreSQL database
createdb arms
# Or use: docker run -d --name postgres -e POSTGRES_DB=arms -e POSTGRES_USER=arms -e POSTGRES_PASSWORD=arms -p 5432:5432 postgres:16-alpine

# 2. Set environment variables
export SPRING_PROFILES_ACTIVE=dev
export DB_USERNAME=arms
export DB_PASSWORD=arms

# 3. Build and run
./mvnw spring-boot:run

# 4. Open http://localhost:8080
```

## Docker Swarm Deployment

> **IMPORTANT:** Always use `redeploy_with_grace.sh` for Swarm deploys. Never run `docker stack deploy` directly after `docker build` — the old container may still be holding ports or DB connections, causing a 500 on startup.

```bash
# Build and deploy, keeping the database
./redeploy_with_grace.sh

# Start over with an empty database (asks first; deletes all evidence)
./redeploy_with_grace.sh --reset

# Scale
docker service scale arms_arms=3

# View logs
docker service logs arms_arms
```

## API Endpoints

### REST API (`/arms/api/v1/`)

| Method | Path | Description |
|--------|------|-------------|
| GET | `/arms/api/v1/campaigns` | List all active campaigns |
| POST | `/arms/api/v1/campaigns` | Create a new campaign (admin) |
| GET | `/arms/api/v1/campaigns/{id}` | Get campaign by ID |
| PUT | `/arms/api/v1/campaigns/{id}` | Update campaign (admin) |
| POST | `/arms/api/v1/campaigns/{id}/sync` | Read scope from the SARM source and apply it |
| GET | `/arms/api/v1/campaigns/{id}/dispatches` | Decisions sent to the source, and whether each is confirmed |
| POST | `/arms/api/v1/campaigns/{id}/runs` | Start a new run |
| POST | `/arms/api/v1/campaigns/{id}/runs/{runId}/activate` | Activate a pending run (admin) |
| POST | `/arms/api/v1/campaigns/{id}/runs/{runId}/close` | Close a run |
| GET | `/arms/api/v1/runs/{id}` | Get run details |
| GET | `/arms/api/v1/runs/{id}/scope-items` | List scope items for a run |
| GET | `/arms/api/v1/runs/{id}/decisions` | List decisions for a run |
| GET | `/arms/api/v1/runs/{id}/report` | Full run report |
| GET | `/arms/api/v1/scope-items/{id}` | Get a scope item (ETag supported) |
| POST | `/arms/api/v1/scope-items/{id}/decisions` | Record a decision |
| GET | `/arms/api/v1/scope-items/{id}/decisions` | Get decision history |
| GET | `/arms/api/v1/intercept/check` | Intercept detail for staff (IdPs use the SARM endpoint) |
| GET | `/arms/api/v1/intercept/health` | Intercept health check |
| GET | `/arms/api/v1/connectors` | List all connectors |
| POST | `/arms/api/v1/connectors` | Create a connector without contacting it (admin) |
| POST | `/arms/api/v1/connectors/register` | Register a SARM source through the capability exchange (admin) |
| GET | `/arms/api/v1/connectors/{id}/test` | Test connector connectivity (admin) |

### SARM endpoints

ARMS is a SARM v0.3 **Attestation Engine**. It exposes:

| Method | Path | Caller | Authentication |
|--------|------|--------|----------------|
| GET | `/sarm/v1/Intercept/check` | Identity Provider | Bearer `ARMS_INTERCEPT_TOKEN` |
| POST | `/sarm/v1/events` | Source System | Bearer token ARMS issued to that source in the capability exchange |

It calls `/sarm/v1/capabilities`, `/sarm/v1/ScopeItems` and `/sarm/v1/Decisions` on each Source System. To see a full round-trip against the SARM toolkit bridge, see [`demo/docker-compose.yml`](demo/docker-compose.yml).

> Status, behavior, open decisions and findings for the SARM repository: [`docs/sarm-roundtrip.md`](docs/sarm-roundtrip.md).

### Web UI Pages

| Path | Description | Auth Required |
|------|-------------|---------------|
| `/` | Home page | No |
| `/login` | Login page | No |
| `/dashboard` | Dashboard with stats | Yes |
| `/campaigns` | Campaign list | Yes |
| `/campaigns/new` | Create campaign form | Admin |
| `/campaigns/{id}` | Campaign detail + run history | Yes |
| `/campaigns/{id}/form` | Edit campaign form | Admin |
| `/campaigns/{id}/start-run` | Start new run form | Admin/Campaign Manager |
| `/campaigns/{id}/runs/{runId}/close` | Close run confirmation | Admin/Campaign Manager |
| `/campaigns/runs/{id}` | Run detail with scope items | Yes |
| `/campaigns/scope-items/{id}` | Scope item detail | Yes |
| `/campaigns/scope-items/{id}/decision-form` | Decision form | Yes |
| `/connectors` | Connector list | Yes |
| `/connectors/new` | Register connector form | Admin |
| `/connectors/{id}` | Edit connector form | Admin |
| `/attest` | Pending items (certifier) | Yes |
| `/attest/bulk` | Bulk attestation | Admin/Certifier |
| `/attest/intercept/{campaignId}` | Intercept decision screen | Yes |
| `/intercept/list` | All pending intercept items | Yes |
| `/admin/campaigns` | Admin campaign list | Admin |
| `/admin/campaigns/{id}/runs` | Admin campaign run history | Admin |
| `/admin/runs/{id}/report` | Single-pane-of-glass run report | Admin |
| `/admin/audit` | Searchable audit log | Auditor |
| `/admin/users` | User management | Admin |
| `/admin/users/new` | Create user form | Admin |
| `/admin/users/{id}/edit` | Edit user form | Admin |
| `/admin/users/{id}/toggle` | Toggle user enabled | Admin |
| `/admin/users/{id}/password` | Reset user password | Admin |
| `DELETE /admin/users/{id}` | Soft delete user | Admin |

## Environment Variables

| Variable | Default | Description |
|----------|---------|-------------|
| `SPRING_PROFILES_ACTIVE` | `dev` | Active Spring profile (`dev` or `prod`) |
| `DB_HOST` | `localhost` | PostgreSQL host |
| `DB_PORT` | `5432` | PostgreSQL port |
| `DB_NAME` | `arms` | Database name |
| `DB_USERNAME` | `arms` | Database username |
| `DB_PASSWORD` | `arms` | Database password |
| `DB_POOL_SIZE` | `20` | HikariCP max pool size (prod only) |
| `ARMS_JWT_SECRET` | *(dev default)* | JWT HMAC signing secret |
| `ARMS_BASE_URL` | *(blank; `http://localhost:8080` in dev)* | Public URL of ARMS. Needed for source systems to send events back; without it they stay synchronous |
| `ARMS_INTERCEPT_TOKEN` | *(blank)* | Token IdPs present to the Intercept Check. Blank refuses every call |
| `ARMS_CORS_ORIGINS` | `http://localhost:3000` | Allowed CORS origins |
| `ARMS_SCHEDULER_ENABLED` | `true` | Open and close runs on their dates, send launch notices and reminders |
| `ARMS_TIMEZONE` | *(server zone)* | Time zone for run start and end dates, e.g. `America/New_York` |
| `ARMS_SAML_SP_KEY`, `ARMS_SAML_SP_CERT` | *(blank)* | ARMS's SAML key (PKCS#8 PEM) and certificate, as resource locations such as `file:/run/secrets/saml_sp_key` |
| `ARMS_FORWARD_HEADERS` | `none` | `framework` behind a TLS-terminating proxy, so single sign-on addresses use the public URL |
| `ARMS_RATE_LIMIT_ENABLED` | `true` | Enable rate limiting (prod only) |
| `ARMS_RATE_LIMIT_RPM` | `60` | Requests per minute |
| `THYMELEAF_CACHE` | `false` (dev) | Enable Thymeleaf cache |
| `REDIS_HOST` | `localhost` | Redis host (prod only) |
| `REDIS_PORT` | `6379` | Redis port (prod only) |

## Single sign-on, scheduling and mail

Sign-in through SAML 2.0 or OIDC identity providers, runs that open and close on their
dates, and launch, reminder and closing mail over SMTP are described in
[`docs/sso-scheduler-mail.md`](docs/sso-scheduler-mail.md).

## Default Login

On first startup in prod, a default admin user is seeded:

- **Username**: `admin`
- **Password**: the `admin_password` secret (`secrets/admin_password.txt`); `admin` only in the `dev` profile

Change the password after first login via the admin UI.

## License

MIT

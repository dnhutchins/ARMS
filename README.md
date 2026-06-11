# ARMS — Attestation & Recertification Management System

University of Virginia — Attestation & Recertification Management System

ARMS is a Java 17 Spring Boot 3.2 application that manages attestation campaigns across identity connectors.
It automates the workflow of creating campaign runs, assigning certifiers, collecting decisions, and producing audit trails.

## Tech Stack

- **Java 17** (LTS) with **Spring Boot 3.2.x** (MVC + REST)
- **Spring Data JPA** with **PostgreSQL 16**
- **Spring Security** with form-login (web UI) + JWT/OAuth2 (API)
- **Thymeleaf** for HTML templates
- **Lombok** to reduce boilerplate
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
# Build and deploy (handles cleanup automatically)
./redeploy_with_grace.sh

# Manual equivalent (if script is unavailable):
docker build -t arms:latest .
docker stack rm arms
sleep 25
docker volume rm arms_postgres_data arms_redis_data
sleep 10
docker stack deploy -c docker-compose-swarm.yml arms

# Scale
docker service scale arms_arms=3

# View logs
docker service logs arms_arms
```

## API Endpoints

| Method | Path | Description |
|--------|------|-------------|
| GET | `/` | Home page (MVC) |
| GET | `/dashboard` | Dashboard page |
| GET | `/api/campaigns` | List campaigns |
| POST | `/api/campaigns` | Create campaign |
| GET | `/api/campaigns/{id}` | Get campaign |
| PUT | `/api/campaigns/{id}` | Update campaign |
| DELETE | `/api/campaigns/{id}` | Soft delete campaign |
| POST | `/api/campaigns/{id}/start` | Start a run |
| GET | `/api/connectors` | List connectors |
| POST | `/api/connectors` | Register connector |
| GET | `/api/runs/{id}` | Get run details |
| GET | `/api/runs/{id}/scope-items` | List scope items |
| POST | `/api/decisions` | Record a decision |
| POST | `/api/attest/bulk` | Bulk attestation |
| GET | `/actuator/health` | Health check |

## MVC Pages

| Path | Description |
|------|-------------|
| `/` | Home page |
| `/dashboard` | Dashboard with stats |
| `/campaigns` | Campaign list |
| `/campaigns/new` | Create campaign form |
| `/campaigns/{id}` | Campaign detail |
| `/campaigns/{id}/edit` | Edit campaign form |
| `/campaigns/{id}/start` | Start run form |
| `/connectors` | Connector list |
| `/connectors/new` | Register connector form |
| `/runs/{id}` | Run detail |
| `/runs/{id}/scope-items` | Scope items list |
| `/attest/bulk` | Bulk attestation page |

## Environment Variables

| Variable | Default | Description |
|----------|---------|-------------|
| `SPRING_PROFILES_ACTIVE` | `dev` | Active Spring profile |
| `DB_HOST` | `localhost` | PostgreSQL host |
| `DB_PORT` | `5432` | PostgreSQL port |
| `DB_NAME` | `arms` | Database name |
| `DB_USERNAME` | `arms` | Database username |
| `DB_PASSWORD` | `arms` | Database password |
| `ARMS_JWT_SECRET` | *(required)* | JWT signing secret |
| `ARMS_CORS_ORIGINS` | `http://localhost:3000` | Allowed CORS origins |
| `ARMS_RATE_LIMIT_ENABLED` | `true` | Enable rate limiting |
| `ARMS_RATE_LIMIT_RPM` | `60` | Requests per minute |
| `THYMELEAF_CACHE` | `false` (dev) | Enable Thymeleaf cache |

## License

MIT

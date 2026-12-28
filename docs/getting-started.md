# Getting Started with CultivOS

## Prerequisites

- Java 21 (Temurin recommended)
- Python 3.11+
- Docker Engine + Compose v2
- Node.js 20+
- Git + GitHub CLI (`gh`)

## Local Development

### 1. Start the infrastructure

```bash
docker compose -f docker-compose.dev.yml --profile core up -d
```

Every service belongs to a profile, so Compose starts nothing without one.

| Profile | Starts |
|---|---|
| `core` | PostgreSQL, Redis, Kafka, Kafka UI, RustFS |
| `auth` | WSO2 Identity Server; use it together with `core` |
| `full` | Everything, including the OpenTelemetry collector |

| Service | Address | Development login |
|---|---|---|
| PostgreSQL 17 + PostGIS | `localhost:5432` | `cultivos` / `cultivos_dev` |
| Redis 7 | `localhost:6379` | None |
| Kafka | `localhost:9092` | None |
| Kafka UI | http://localhost:8080 | None |
| RustFS (S3 API) | http://localhost:9000 | `cultivos` / `cultivos_dev` |
| RustFS console | http://localhost:9001/rustfs/console/ | Same as the S3 API |
| WSO2 Identity Server | https://localhost:9443/console | `admin` / `admin` |

These logins are for local development only. WSO2 Identity Server uses a self-signed certificate, so the browser shows a warning. It is not configured for CultivOS yet.

If a port is already in use, for example by a PostgreSQL installed on your computer, stop that program first.

On first boot, `infra/db/init/01-create-databases.sql` creates one database per service.

### 2. Verify infrastructure

```bash
docker compose -f docker-compose.dev.yml --profile full ps
psql postgresql://cultivos:cultivos_dev@localhost:5432/cultivos_db -c '\l'
```

To stop the stack, use the same profiles with `down`. Adding `-v` also deletes all local data:

```bash
docker compose -f docker-compose.dev.yml --profile full down
```

### 3. Run a service

```bash
cd services/identity-service
./mvnw spring-boot:run
```

## Service Ports

| Service | Port |
|---|---|
| identity-service | 8081 |
| field-service | 8082 |
| ai-crop-service | 8083 |
| cultivation-service | 8084 |
| marketplace-service | 8085 |

Kafka topics and service requirements are in [CultivOS-Spec](https://github.com/Ravindu56/CultivOS-Spec).

## Branch Naming

```
feature/STORY-001-user-registration
hotfix/BUG-042-jwt-expiry
release/v1.0.0
```

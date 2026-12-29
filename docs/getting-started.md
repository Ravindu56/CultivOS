# Getting Started with CultivOS

## Prerequisites

- Java 21 (Temurin recommended)
- Python 3.12+
- Docker Engine + Compose v2
- Node.js 20+
- Git + GitHub CLI (`gh`)

## Local Development

### 1. Start the infrastructure

```bash
docker compose -f docker-compose.dev.yml --profile core --profile keycloak up -d
```

Every service belongs to a profile, so Compose starts nothing without one.

| Profile | Starts |
|---|---|
| `core` | PostgreSQL, Redis, Kafka, Kafka UI, RustFS, edge proxy |
| `keycloak` | Keycloak, for daily sign-in; use it together with `core` |
| `auth` | WSO2 Identity Server, for sign-in work and release checks; use it together with `core` |
| `test` | Test issuer, for automated tests only |
| `full` | `core`, WSO2 Identity Server and the OpenTelemetry collector |

| Service | Address | Development login |
|---|---|---|
| PostgreSQL 17 + PostGIS | `localhost:5432` | `cultivos` / `cultivos_dev` |
| Redis 7 | `localhost:6379` | None |
| Kafka | `localhost:9092` | None |
| Kafka UI | http://localhost:8080 | None |
| RustFS (S3 API) | http://localhost:9000 | `cultivos` / `cultivos_dev` |
| RustFS console | http://localhost:9001/rustfs/console/ | Same as the S3 API |
| Edge proxy, the address the app uses | http://localhost:8000 | None |
| Keycloak | http://localhost:8180 | `admin` / `admin` |
| WSO2 Identity Server | https://localhost:9443/console | `admin` / `admin` |

These logins are for local development only. WSO2 Identity Server uses a self-signed certificate, so the browser shows a warning. It is not configured for CultivOS yet.

### Test users and tokens

Keycloak has one invented user for each role. All use the password `cultivos_dev`.

| Phone (user name) | Role | Phone (user name) | Role |
|---|---|---|---|
| `+94700000001` | `FARMER` | `+94700000005` | `RETAILER` |
| `+94700000002` | `FIELD_OFFICER` | `+94700000006` | `CONSUMER` |
| `+94700000003` | `REGIONAL_MANAGER` | `+94700000007` | `SUPPLIER` |
| `+94700000004` | `TRADER` | `+94700000008` | `SUPER_ADMIN` |

Get a farmer's token:

```bash
curl -s http://localhost:8180/realms/cultivos/protocol/openid-connect/token \
  -d grant_type=password -d client_id=cultivos-dev-cli \
  --data-urlencode username=+94700000001 -d password=cultivos_dev
```

Users are kept when the container is recreated. The realm is `infra/keycloak/cultivos-realm.json`, and Keycloak reads it only when its volume is empty. After changing the file, run this. It deletes all Keycloak users you added:

```bash
docker compose -f docker-compose.dev.yml --profile keycloak down keycloak
docker volume rm cultivos-dev_keycloakdata
```

### Use a connected Android phone

Turn on USB debugging, then make the laptop's addresses available on the phone:

```bash
adb reverse tcp:8000 tcp:8000
adb reverse tcp:8180 tcp:8180
```

The phone now opens `http://localhost:8000` and `http://localhost:8180` like the laptop does. Repeat this after reconnecting the phone.

### Request limits

The edge proxy allows 5 registrations an hour and 100 other requests a minute for each address, and all local clients share one address. To reset the counters, run `docker restart cultivos-edge`.

If a port is already in use, for example by a PostgreSQL installed on your computer, stop that program first.

On first boot, `infra/db/init/01-create-databases.sql` creates one database per service.

### 2. Verify infrastructure

```bash
docker compose -f docker-compose.dev.yml --profile core --profile keycloak ps
psql postgresql://cultivos:cultivos_dev@localhost:5432/cultivos_db -c '\l'
```

To stop the stack, use the same profiles with `down`. Adding `-v` also deletes all local data:

```bash
docker compose -f docker-compose.dev.yml --profile core --profile keycloak down
```

### 3. Run a service

```bash
cd services/field-service
./mvnw spring-boot:run
```

field-service creates its tables and loads invented areas when it starts. Put an `access_token` from [Test users and tokens](#test-users-and-tokens) in `TOKEN` and go through the edge proxy:

```bash
curl -s "http://localhost:8000/api/v1/areas?type=DISTRICT" -H "Authorization: Bearer $TOKEN"
```

It saves events in an outbox table and sends them to Kafka about once a second. If Kafka is not running, requests still work and the events wait. To see them, open the topics `field.changed` and `field.deleted` in Kafka UI at `http://localhost:8080`.

Its tests start their own PostGIS and Kafka containers, so they need Docker but not the development stack:

```bash
./mvnw verify
```

cultivation-service starts the same way from `services/cultivation-service`. It reads fields from field-service, so start field-service too, or saving a plan returns 503. It follows `field.changed` and `field.deleted`. An event that fails five times goes to `field.changed.dlt` or `field.deleted.dlt`.

Planting totals are calculated once a day at 02:00 Sri Lanka time, or soon after the service starts if it was off. During development, calculate them at once with this command. The service can keep running:

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments=run-totals
```

ai-crop-service is written in Python:

```bash
cd services/ai-crop-service
python3 -m venv .venv
.venv/bin/pip install -r requirements-dev.txt
ALLOW_TEST_RULES=true .venv/bin/python -m app
```

No crop has confirmed facts yet, so the only rule file is `rules/test-rules.json`. Its values are invented. The service refuses to start with it unless `ALLOW_TEST_RULES=true`. Never use this setting where real farmers sign in.

It reads the field from field-service and the crop history from cultivation-service. If either is not running, a new recommendation returns 503. Run its tests, which need Docker, with `.venv/bin/pytest`.

identity-service starts the same way as field-service from `services/identity-service`, but still needs its own signing keys until #31.

### 4. Load demo data

Without farmers and plans, almost every planting total says "Too few to show". This command adds 120 invented farmers with 160 fields and their plans. It needs `psql`, and tables that field-service and cultivation-service create when they start for the first time.

```bash
tools/demo-data/demo-data load     # run it again to start over
tools/demo-data/demo-data check    # confirms that the totals show every situation of the demo
tools/demo-data/demo-data remove   # deletes the demo data and nothing else
```

It works on `localhost` only. `load` and `check` stop if a database has fields of anyone but the demo farmers and the test users.

The test farmer `+94700000001` starts without fields, because the demonstration begins with drawing one. Delete that field before the next demonstration and run `load` again. The situations and a five-minute script are in [Demo data](https://github.com/Ravindu56/CultivOS-Spec/blob/main/product/demo-data.md).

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

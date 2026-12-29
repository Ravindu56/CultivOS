# CultivOS 🌾
### Sri Lanka's Modular Open Source Agriculture Platform (MOSAP)

> AI-driven crop recommendations · GIS field mapping · Open marketplace · Farmer–officer coordination · Seed & input management · National analytics

[![CI — Java Services](https://github.com/Ravindu56/CultivOS/actions/workflows/ci-java-services.yml/badge.svg)](https://github.com/Ravindu56/CultivOS/actions/workflows/ci-java-services.yml)
[![CI — AI Crop Service](https://github.com/Ravindu56/CultivOS/actions/workflows/ci-python-service.yml/badge.svg)](https://github.com/Ravindu56/CultivOS/actions/workflows/ci-python-service.yml)

CultivOS is a cloud-native, microservice-based agricultural operating system for Sri Lanka. It unifies field intelligence, farmer coordination (GN divisions), resource management, and direct farmer-to-buyer trading in one platform.

**Status legend:** ✅ Built · 🚧 In progress · 📋 Planned

> CultivOS is under active development. The stack below is the v1.0 target (WSO2-first). The Status column shows what exists in this repository today.

---

## Technology Stack (v1.0 target)

| Layer | Primary | Fallback / Dev profile | Status |
|---|---|---|---|
| Identity & Access | WSO2 Identity Server 7.1.0 | Keycloak 26.8.x (daily development) | 🚧 Container in compose; identity-service still issues its own RS256 JWTs. Migration to WSO2 IS planned for Phase 1 |
| API Gateway | WSO2 API Manager 4.5.0 | Apache APISIX / Spring Cloud Gateway | 📋 Planned (Phase 2) |
| Integration | WSO2 Micro Integrator 4.4.0 | Apache Camel | 📋 Planned (Phase 3, CROPIX / DoA) |
| Core services | Spring Boot (Java 21) | — | 🚧 identity-service implemented; other services are placeholders |
| AI service | Python 3.12 · FastAPI | — | ✅ Rule-based crop recommendations with test rules |
| MLOps & serving | MLflow 3.x + Triton Inference Server | — | 📋 Planned (Phase 3) |
| Geospatial | GeoServer + PostGIS 3.5 | QGIS Server | 🚧 PostGIS 17-3.5 in compose; GeoServer planned (Phase 2) |
| Message broker | Apache Kafka 4.3.x (KRaft) + Strimzi | — | 🚧 Kafka 4.3.1 KRaft in compose; Strimzi planned for Kubernetes |
| Data storage | PostgreSQL 17+ · Redis 7 · RustFS (S3) | — | ✅ Defined in `docker-compose.dev.yml` |
| Search & analytics | OpenSearch 3.x | — | 📋 Planned (Phase 2) |
| Observability | OpenTelemetry · Prometheus · Grafana | Jaeger | 🚧 OTel collector in compose; Prometheus and Grafana planned |
| Mobile app | Flutter | — | 📋 Planned, in a separate repository |
| Web portal | React.js + TypeScript | — | 📋 Planned (placeholder directory) |
| Deployment | Kubernetes · Helm · ArgoCD | — | 📋 Planned (`infra/helm` and `infra/k8s` are placeholders) |
| CI | GitHub Actions | — | ✅ Java and Python workflows present |

Specifications, API contracts and decision records live in [CultivOS-Spec](https://github.com/Ravindu56/CultivOS-Spec).

---

## Services & Local Ports

| Service | Port | Modules | Stack | Status |
|---|---|---|---|---|
| identity-service | 8081 | identity, profile, admin | Spring Boot | 🚧 Register, login, refresh, JWT filter, RBAC, Flyway with 8 role seeds. Moving to WSO2 IS |
| field-service | 8082 | registry, gis | Spring Boot + PostGIS | 🚧 Fields, soil records, reference areas and field events. Officer view comes in Slice 2 |
| ai-crop-service | 8083 | recommendation | Python FastAPI | ✅ Recommendations with reasons, in English, Sinhala and Tamil |
| cultivation-service | 8084 | cultivation, notification, resource | Spring Boot | 🚧 Crop history, planting plans and planting totals. Officer estimates and kanna decisions come in Slice 2 |
| marketplace-service | 8085 | market, payment | Spring Boot | 📋 Planned (Phase 2) |

Port 8000 is a plain NGINX edge proxy, which WSO2 API Manager can replace in Phase 2. Reporting has no service until Phase 3.

---

## Phased Roadmap

| Phase | Scope | Key components |
|---|---|---|
| Phase 1 | Registration, fields, AI recommendations, cultivation tracking, notifications | WSO2 IS, identity, field, AI crop, cultivation, Kafka, PostGIS |
| Phase 2 | Marketplace, payments, GIS, inputs | WSO2 APIM, marketplace, GeoServer, OpenSearch |
| Phase 3 | Advanced analytics + full AI | WSO2 Micro Integrator (CROPIX), MLflow + Triton, reporting, dashboards |

---

## Repository Layout (Monorepo)

```
services/          5 backend services (4 Spring Boot + 1 FastAPI)
apps/web-portal    React.js + TypeScript portal (placeholder)
infra/db           PostgreSQL init scripts
infra/otel         OpenTelemetry collector config
infra/helm         Helm charts (placeholder)
infra/k8s          Kubernetes manifests (placeholder)
tools/demo-data    Invented farmers, fields and plans for demonstrations and tests
docs/              Developer setup guide
.github/           CI workflows, issue & PR templates
```

---

## Quick Start

```bash
docker compose -f docker-compose.dev.yml --profile core --profile keycloak up -d
```

This starts PostgreSQL + PostGIS, Redis, Kafka 4.3 (KRaft), Kafka UI, RustFS, the edge proxy on port 8000 and Keycloak on port 8180. A profile is required: without one, Compose starts nothing. The `auth` profile adds WSO2 Identity Server, which is not configured or used by any service yet, and `full` starts everything except Keycloak and the test issuer.

Full guide: [docs/getting-started.md](docs/getting-started.md)

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Branch from `develop`, PR back to `develop`, conventional commits.

## License

MIT — see [LICENSE](LICENSE)

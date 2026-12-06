# Enterprise Banking Suite — 6 POCs + Shared Platform + Java/Spring Lab

A unified, production-style enterprise Java 21 / Spring Boot 4.2.0 / React 19 / Zustand 5 / Kubernetes / Istio monorepo containing:
- **`java-spring-lab/`**: Runnable, JUnit 5 tested demonstrations of Java 17 & 21, Virtual Threads vs Platform Thread Pools, `ReentrantLock` vs `Semaphore` vs `CountDownLatch`, Spring Core internals, all 8 Spring Templates/Clients, and **Spring Proxy vs AspectJ CTW `@Transactional`**.
- **`shared-platform/`**:
  - `security/` (`jwt-security`, `oauth2-client`) — RS256 JWT validation (iss/aud/exp/JTI revocation), Keycloak RBAC, OAuth2 M2M client credentials relay
  - `api-gateway/` — Spring Cloud Gateway Server WebFlux (`2026.0.0`) routing POCs 1–6
  - `saga-framework/saga-orchestrator/` — Reusable persistent Saga orchestrator with retries, timeouts, idempotency, reverse compensation, restart `RecoveryManager`, audit history, and DLQ
  - `messaging/` (`kafka-common`, `camel-common`) — Kafka envelopes + Lettuce Sync/Async/Reactive + Distributed Lock + Streams facade + Camel DLQ base
  - `observability/banking-observability/` — OpenTelemetry + Micrometer + Prometheus metrics
  - `frontend/shared-kit/` — React 19 + Zustand 5 (`persist`, `devtools`, `immer`, `redux`, `combine`, `subscribeWithSelector`) + 15 shared hooks + `BankingShell`
- **6 Independent Business POCs**:
  1. [poc-1-account-management/](poc-1-account-management/README.md) — Digital Banking & Account Onboarding (`:8081`, `:3001`)
  2. [poc-2-payment-platform/](poc-2-payment-platform/README.md) — Real-Time Payment, Ledger & Outbox (`:8082`, `:3002`)
  3. [poc-3-integration-platform/](poc-3-integration-platform/README.md) — Core Banking Middleware with 28 Camel EIPs & Spring Integration (`:8083`, `:3003`)
  4. [poc-4-settlement-platform/](poc-4-settlement-platform/README.md) — Distributed Settlement: Narayana XA/JTA 2PC vs Saga vs Outbox + Reconciliation (`:8084`, `:3004`)
  5. [poc-5-fraud-engine/](poc-5-fraud-engine/README.md) — Real-Time Fraud Engine with Kafka Streams (`:8086`) + **WebFlux Reactive SSE (`:8088`)** + UI (`:3005`)
  6. [poc-6-itsm-automation/](poc-6-itsm-automation/README.md) — ITSM & AIOps Incident Automation + ServiceNow Camel route (`:8087`, `:3006`)
- **`infrastructure/`**: Docker multi-stage build, **AWS EC2 deployment (`infrastructure/aws-ec2/` with Terraform, User-Data, Nginx SSE proxy & `deploy-ec2` scripts)**, Docker Compose (Postgres 17, Redis 7, Kafka KRaft, Keycloak 26, OTel Collector, Tempo, Prometheus, 6 Grafana dashboards), Kubernetes namespaces, reusable Helm chart (`helm/banking-service`), and Istio mTLS/Canary/Fault-Injection policies.

## Architecture Flows & Technology Matrix
See **[COMPLETE_LLD_FLOW_AND_TECH_ARCHITECTURE.md](COMPLETE_LLD_FLOW_AND_TECH_ARCHITECTURE.md)** (single master doc with LLD diagrams, flows, tech rationale & JDK/`CompletableFuture` methods), [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md) (complete React 19 Hooks + Zustand 5 UI LLD across all 6 projects), [FLOW_AND_TECH_STACK.md](FLOW_AND_TECH_STACK.md), and each POC's `FLOW_AND_TECH.md` for end-to-end diagrams and exact technologies used.

## Quick Start

```powershell
# 1. Run full backend test suite (JDK 21)
.\build.ps1 test

# 2. Build & verify all 7 React 19 Hooks + Zustand 5 frontend workspaces (pure JS/JSX, no TypeScript)
npm install
npm run build

# 3. Start local shared infrastructure (Postgres, Kafka, Redis, Keycloak, OTel, Tempo, Prometheus, Grafana)
docker compose -f infrastructure/compose/docker-compose.yml up -d
```

## WebFlux + WebClient Coverage (3 POCs + Gateway)
- **POC 2 (`payment-platform-service`):** Non-blocking `WebClient` pre-check (`Mono`) + live payment `Flux` SSE stream
- **POC 3 (`integration-hub-service`):** Non-blocking `WebClient` partner dispatch (`Mono`) with DLQ fallback + `Flux` SSE stream
- **POC 5 (`fraud-reactive-stream-service`):** Dedicated WebFlux Netty server (`:8088`), `Mono.zip` + `WebClient` watchlist enrichment + `ReactiveStringRedisTemplate` + SSE alerts

## AWS EC2 Deployment
See [infrastructure/aws-ec2/README.md](infrastructure/aws-ec2/README.md) for Terraform provisioning (`t3.xlarge`), cloud-init bootstrap (`user-data-ec2.sh`), Nginx edge routing (`nginx-ec2.conf`), and remote `deploy-ec2.ps1` / `deploy-ec2.sh`.

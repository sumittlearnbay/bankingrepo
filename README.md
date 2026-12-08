# Enterprise Banking Suite — 6 POCs + Shared Platform + Java/Spring Lab

A unified, production-style enterprise Java 21 / Spring Boot 4.2.0 / React 19 / Zustand 5 / Kubernetes / Istio monorepo containing:
- **`java-spring-lab/`**: Runnable, JUnit 5 tested demonstrations of Java 17 & 21, Virtual Threads vs Platform Thread Pools, `ReentrantLock` vs `Semaphore` vs `CountDownLatch`, Spring Core internals, all 8 Spring Templates/Clients, and **Spring Proxy vs AspectJ CTW `@Transactional`**.
- **`shared-platform/`**:
  - `security/` (`jwt-security`, `oauth2-client`) — RS256 JWT validation (iss/aud/exp/JTI revocation), Keycloak RBAC, OAuth2 M2M client credentials relay
  - `api-gateway/` — Spring Cloud Gateway Server WebFlux (`2026.0.0`) routing POCs 1–6
  - `saga-framework/saga-orchestrator/` — Reusable persistent Saga orchestrator (`SagaOrchestrator`, `RecoveryManager`, audit, DLQ) + **`FluxRepository` / `JpaFluxRepository`** (JPA-to-Reactor `Mono`/`Flux` bridge) & **`ReactiveOperatorsSupport`** (`Mono.zip`, `Flux.concat`, `Flux.merge`, `Flux.zip`, `Publisher.subscribe` backpressure)
  - `messaging/` (`kafka-common`, `camel-common`) — Kafka envelopes + Lettuce Sync/Async/Reactive + Distributed Lock + Streams facade + Camel DLQ base
  - `observability/banking-observability/` — OpenTelemetry + Micrometer + Prometheus metrics
  - `frontend/shared-kit/` — React 19 + Zustand 5 (`persist`, `devtools`, `immer`, `redux`, `combine`, `subscribeWithSelector`) + 16 shared hooks + `BankingShell`
- **6 Independent Business POCs (All 6 implement REST, gRPC, GraphQL, Spring WebFlux SSE & `WebClient`):**
  1. [poc-1-account-management/](poc-1-account-management/README.md) — Digital Banking & Account Onboarding (`:8081` HTTP, `:9091` gRPC, `/graphql`, `:3001` UI)
  2. [poc-2-payment-platform/](poc-2-payment-platform/README.md) — Real-Time Payment, Ledger & Outbox (`:8082` HTTP, `:9092` gRPC, `/graphql`, `:3002` UI)
  3. [poc-3-integration-platform/](poc-3-integration-platform/README.md) — Core Banking Middleware with 28 Camel EIPs & Spring Integration (`:8083` HTTP, `:9093` gRPC, `/graphql`, `:3003` UI)
  4. [poc-4-settlement-platform/](poc-4-settlement-platform/README.md) — Distributed Settlement: Narayana XA/JTA 2PC vs Saga vs Outbox + Reconciliation (`:8084` HTTP, `:9094` gRPC, `/graphql`, `:3004` UI)
  5. [poc-5-fraud-engine/](poc-5-fraud-engine/README.md) — Real-Time Fraud Engine with Kafka Streams (`:8086` HTTP, `:9095` gRPC, `/graphql`) + **WebFlux Reactive SSE (`:8088`)** + `:3005` UI
  6. [poc-6-itsm-automation/](poc-6-itsm-automation/README.md) — ITSM & AIOps Incident Automation + ServiceNow Camel route (`:8087` HTTP, `:9096` gRPC, `/graphql`, `:3006` UI)
- **`infrastructure/`**: Docker multi-stage build, **AWS EC2 deployment (`infrastructure/aws-ec2/` with Terraform, User-Data, Nginx SSE proxy & `deploy-ec2` scripts)**, Docker Compose (Postgres 17, Redis 7, Kafka KRaft, Keycloak 26, OTel Collector, Tempo, Prometheus, 6 Grafana dashboards), Kubernetes namespaces, reusable Helm chart (`helm/banking-service`), and Istio mTLS/Canary/Fault-Injection policies.

## Multi-Protocol Coverage Across ALL 6 POCs
Every business POC (`poc-1` through `poc-6`) exposes and verifies in automated JUnit 5 tests:
- **gRPC (`spring-boot-starter-grpc-server` + `protobuf-maven-plugin`):** `.proto` contracts (`account_service.proto`, `payment_service.proto`, `integration_service.proto`, `settlement_service.proto`, `fraud_service.proto`, `itsm_service.proto`) on ports `:9091`–`:9096`
- **GraphQL (`spring-boot-starter-graphql`):** `schema.graphqls` with `@QueryMapping`, `@MutationMapping`, `@SubscriptionMapping` at `/graphql` (+ GraphiQL)
- **Spring WebFlux (`Mono`/`Flux`/`Sinks.Many` + `JpaFluxRepository` + `Publisher.subscribe`):** All 6 POCs expose `/reactive/pipeline` & `/reactive/stream` (SSE) and extend `JpaFluxRepository<Entity, ID>` (`AccountFluxRepository`, `PaymentFluxRepository`, `IntegrationFluxRepository`, `SettlementFluxRepository`, `FraudFluxRepository`, `IncidentFluxRepository` + `ReactiveFraudFluxRepository`), demonstrating `Mono.just`/`defer`/`fromCallable`/`zip`/`when`/`firstWithValue`/`flatMapMany`/`switchIfEmpty`/`defaultIfEmpty`, `Flux.concat`/`merge`/`zip`/`concatMap`/`buffer`/`reduce`/`distinct`/`take`, and explicit `Publisher.subscribe(Subscriber)` backpressure
- **`WebClient` + Resilience4j Circuit Breaker:** Non-blocking HTTP calls wrapped by `BankingCircuitBreakerService` (`CircuitBreakerOperator`, Micrometer metrics, `/circuit-breaker` inspection/trip controls) + API Gateway `CircuitBreaker` filters (`poc1GatewayCb`–`poc6GatewayCb` -> `/fallback/{service}`)
- **Elasticsearch 8.17 (`BankingElasticSearchService` + `ElasticBankingDocument`):** Reactive `PUT /{index}/_doc/{id}` indexing & `POST /{index}/_search` (`multi_match` DSL) exposed at `/search?q=` across all 6 POCs (`poc1-accounts`–`poc6-incidents`, `poc5-reactive-alerts`) inside dedicated Resilience4j Circuit Breakers with local fallback mirror
- **Spring Batch 6 + AWS Lambda Java 21 + AWS EC2 Cloud Automation (POC 2 & POC 4):** [`infrastructure/aws-lambda`](infrastructure/aws-lambda/pom.xml) (`BankingLambdaHandler`) + Terraform [`lambda.tf`](infrastructure/aws-ec2/terraform/lambda.tf) integrated into POC 2 (`paymentReconciliationJob`, `/api/v1/payments/batch/reconcile`, `/lambda/notify`, `/cloud/status`) and POC 4 (`settlementClearingJob`, `/api/v1/settlements/batch/clearing`, `/lambda/clearing`, `/cloud/status`)

## Architecture Flows & Technology Matrix
See **[COMPLETE_LLD_FLOW_AND_TECH_ARCHITECTURE.md](COMPLETE_LLD_FLOW_AND_TECH_ARCHITECTURE.md)** (master LLD diagrams, flows, tech rationale & JDK/`CompletableFuture` methods), **[INTERVIEW_130_SENIOR_ARCHITECT_QA.md](INTERVIEW_130_SENIOR_ARCHITECT_QA.md)** (130 Senior/Architect Q&A mapped to this repo: 50 React+Spring scenarios, 30 React advanced, 50 Java 17/21), **[SYSTEM_200_QA_WITH_SOURCE_REFS.md](SYSTEM_200_QA_WITH_SOURCE_REFS.md)** (200 system-anchored Q&As with source code references across all 10 platform domains), [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md), [FLOW_AND_TECH_STACK.md](FLOW_AND_TECH_STACK.md), and each POC's `FLOW_AND_TECH.md`.

## Quick Start

```powershell
# 1. Run full backend + pure React Hooks verification (JDK 21 + Vite 6)
.\verify-all.ps1

# 2. Package all deployable boot JARs
.\build.ps1 package -DskipTests

# 3. Start local shared infrastructure (Postgres, Kafka, Redis, Keycloak, OTel, Tempo, Prometheus, Grafana)
docker compose -f infrastructure/compose/docker-compose.yml up -d
```

## Kubernetes, Docker & AWS EC2 Locations
All container, cluster, and cloud deployment artifacts live centrally under `infrastructure/` and `scripts/` so all 6 POCs share unified templates:

| Stack | Exact Location(s) | Covers |
| :--- | :--- | :--- |
| **Kubernetes Namespaces & Storage** | [infrastructure/kubernetes/namespaces-and-storage.yaml](infrastructure/kubernetes/namespaces-and-storage.yaml) | Namespaces `poc-1`–`poc-6` (`istio-injection: enabled`) + PVCs |
| **Helm Chart (K8s Templates & Values)** | [infrastructure/helm/banking-service/](infrastructure/helm/banking-service/Chart.yaml), [values-poc1.yaml](infrastructure/helm/banking-service/values-poc1.yaml)–[values-poc6.yaml](infrastructure/helm/banking-service/values-poc6.yaml), [values-poc5-reactive.yaml](infrastructure/helm/banking-service/values-poc5-reactive.yaml), [scripts/deploy-helm-all.ps1](scripts/deploy-helm-all.ps1) | `Deployment`, `Service`, `HPA`, `ConfigMap`, `Secret` for all 6 POCs + one-command deploy script |
| **Istio Service Mesh** | [infrastructure/istio/banking-mesh-policies.yaml](infrastructure/istio/banking-mesh-policies.yaml), [infrastructure/istio/poc2-to-poc6-mesh.yaml](infrastructure/istio/poc2-to-poc6-mesh.yaml) | `STRICT` mTLS, Canary routing, fault injection |
| **Docker & Compose** | [infrastructure/docker/Dockerfile.service](infrastructure/docker/Dockerfile.service), [.dockerignore](.dockerignore), [infrastructure/compose/docker-compose.yml](infrastructure/compose/docker-compose.yml), [infrastructure/compose/docker-compose.services.yml](infrastructure/compose/docker-compose.services.yml) | Multi-stage Java 21 image + infra stack + all 6 POCs (HTTP `8081`–`8088` & gRPC `9091`–`9096`) |
| **AWS EC2 (Terraform + SSH + Nginx)** | [infrastructure/aws-ec2/README.md](infrastructure/aws-ec2/README.md), [terraform/main.tf](infrastructure/aws-ec2/terraform/main.tf), [terraform/lambda.tf](infrastructure/aws-ec2/terraform/lambda.tf), [user-data-ec2.sh](infrastructure/aws-ec2/user-data-ec2.sh), [deploy-ec2.ps1](infrastructure/aws-ec2/deploy-ec2.ps1), [deploy-ec2.sh](infrastructure/aws-ec2/deploy-ec2.sh), [docker-compose.ec2.yml](infrastructure/aws-ec2/docker-compose.ec2.yml), [nginx-ec2.conf](infrastructure/aws-ec2/nginx-ec2.conf) | `t3.xlarge` EC2 provisioning, AWS Lambda Function URLs (`poc2` & `poc4`), cloud-init build/boot, SSE-capable Nginx edge proxy |
| **AWS Lambda Java 21 Serverless** | [infrastructure/aws-lambda/pom.xml](infrastructure/aws-lambda/pom.xml), [`BankingLambdaHandler.java`](infrastructure/aws-lambda/src/main/java/com/banking/lambda/BankingLambdaHandler.java) | Java 21 `RequestHandler` (`banking-aws-lambda`) invoked from POC 2 & POC 4 Spring Batch 6 jobs |

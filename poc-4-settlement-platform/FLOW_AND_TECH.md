# POC 4 — Flow & Technology Breakdown (Distributed Transaction & Settlement Platform)

**Services:** `settlement-service` (`:8084` HTTP, `:9094` gRPC, `/graphql` GraphQL) · Frontend `@banking/poc4-ui` (`:3004`)

## 1. Step-by-Step Execution Flow

```mermaid
flowchart TB
    UI["POC 4 React Hooks UI (:3004)<br/>useReducer (XA_2PC / SAGA / OUTBOX) + useOptimistic"] --> HUB["SettlementController (:8084) / GraphQL (/graphql) / gRPC (:9094)"]
    HUB -->|"Path A: Strong ACID"| XA["TwoPhaseCommitCoordinator (Narayana JTA)<br/>enlistResource(xa_settlement) + enlistResource(xa_ledger) -> tm.commit() / tm.rollback()"]
    HUB -->|"Path B: Eventual + Compensation"| SAGA["SettlementSagaService<br/>RESERVE_FUNDS -> EXECUTE_SETTLEMENT (+ Outbox) -> POST_LEDGER -> RECONCILE -> CONFIRM"]
    HUB -->|"Path C: Clearing Notification"| WC["ReactiveSettlementNotifierService (WebFlux + WebClient)<br/>POST notify + Retry.backoff -> Sinks.Many SSE & GraphQL settlementEvents"]
    HUB -->|"Path D: Audit Check"| REC["runFinancialReconciliation()<br/>Compares SettlementRecord total vs SettlementLedgerEntry total"]
```

## 2. Technology Stack Used

| Layer | Technologies Implemented |
|---|---|
| **Distributed Transactions** | **Narayana JTA/XA (`7.3.4.Final`) Two-Phase Commit (2PC)** across dual `XAConnection`/`XAResource` databases (`xa_settlement`, `xa_ledger`) |
| **APIs (REST, gRPC, GraphQL, WebFlux)** | Spring MVC + **gRPC** (`settlement_service.proto`, `SettlementGrpcServiceImpl` `:9094`), **GraphQL** (`schema.graphqls`, `SettlementGraphQlController` Query/Mutation/Subscription), **Spring WebFlux & `WebClient`** (`ReactiveSettlementNotifierService` `Mono`/`Flux`/`Sinks.Many`/SSE) |
| **Saga & Outbox** | Shared `SagaOrchestrator` (reverse compensation on ledger & reservation), `SettlementOutbox` atomic write, `runFinancialReconciliation()` |
| **Backend & Persistence** | Java 21, Spring Boot 4.2.0 MVC + Data JPA, PostgreSQL / H2 (`JdbcDataSource` XA), `TransactionTemplate` |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useReducer`, `useOptimistic`, `useTransition`, `useCallback`), `BankingShell`, Vite 6 |
| **Spring Batch 6 + AWS Lambda** | Spring Batch `6.1.0` (`SettlementClearingBatchConfig`: chunk `<SettlementRecord, ElasticBankingDocument>` -> `settlementReconcileAndLambdaStep`) + `Poc4AwsCloudService` (`WebClient` -> Lambda Function URL via `poc4-aws-lambda-cb` CB) |
| **Observability & Deploy** | OpenTelemetry, Prometheus, Grafana (`poc4-settlement.json`), Elasticsearch (`poc4-settlements`), Docker, Helm (`values-poc4.yaml`), Istio, AWS EC2 + Lambda Terraform ([`lambda.tf`](../infrastructure/aws-ec2/terraform/lambda.tf)) |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

- **Reactor & Flux Repository Layer:** Uses `SettlementFluxRepository` (`JpaFluxRepository` / `FluxRepository`) and exposes `/api/v1/settlements/reactive/pipeline` covering `Mono.zip`, `Mono.when`, `Mono.firstWithValue`, `Flux.concat`, `Flux.merge`, `Flux.zip`, `flatMapMany`, `buffer`, `reduce`, and `Publisher.subscribe(Subscriber)` backpressure.

- **Circuit Breaker & Elasticsearch:** Downstream `WebClient` & indexing run inside Resilience4j Circuit Breaker `poc4-clearing-cb` (`GET/POST /api/v1/settlements/circuit-breaker`), indexing [`ElasticBankingDocument`](../shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/ElasticBankingDocument.java) into `poc4-settlements` with `multi_match` full-text search at `GET /api/v1/settlements/search?q=...` and local mirror fallback when ES is offline.

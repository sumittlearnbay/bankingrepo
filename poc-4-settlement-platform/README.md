# POC 4 — Distributed Transaction & Settlement Platform

**Ports:** Backend `:8084` HTTP · `:9094` gRPC · `/graphql` GraphQL (`settlement-service`) · Frontend `:3004` (`@banking/poc4-ui`)  
**API Gateway Route:** `/api/v1/settlements/**`, `/api/v1/reconciliation/**` -> `http://poc4-settlement:8084`

## 1. Business Objective & Architecture

Directly compares and implements three distributed consistency strategies alongside **gRPC**, **GraphQL**, and **Spring WebFlux/`WebClient`**:
1. **XA / JTA Two-Phase Commit (2PC)** via Narayana (`7.3.4.Final`) across two independent XA databases (`xa_settlement` and `xa_ledger`).
2. **Saga Orchestration (`POC4_SETTLEMENT`)** with reverse compensation across settlement records and ledger entries.
3. **Transactional Outbox + Financial Reconciliation** (`SettlementOutbox` + `runFinancialReconciliation()`).

```mermaid
flowchart TB
    subgraph XA["1. Narayana XA / 2PC (Strong ACID)"]
      TM[TransactionManager] --> DB1[(xa_settlement)]
      TM --> DB2[(xa_ledger)]
    end
    subgraph SAGA["2. Settlement Saga + Outbox + WebFlux/gRPC/GraphQL"]
      S1[RESERVE_FUNDS] --> S2[EXECUTE_SETTLEMENT + Outbox] --> S3[POST_LEDGER] --> S4[RECONCILE] --> S5[CONFIRM]
    end
```

## 2. Key Implemented Components

- **Real Narayana 2PC ([`TwoPhaseCommitCoordinator.java`](settlement-service/src/main/java/com/banking/poc4/xa/TwoPhaseCommitCoordinator.java)):** Atomic 2PC commit & rollback across dual XA connections.
- **gRPC Service ([`settlement_service.proto`](settlement-service/src/main/proto/settlement_service.proto), [`SettlementGrpcServiceImpl.java`](settlement-service/src/main/java/com/banking/poc4/grpc/SettlementGrpcServiceImpl.java)):** `ExecuteSettlement` and `GetReconciliation` on `:9094`.
- **GraphQL API ([`schema.graphqls`](settlement-service/src/main/resources/graphql/schema.graphqls), [`SettlementGraphQlController.java`](settlement-service/src/main/java/com/banking/poc4/graphql/SettlementGraphQlController.java)):** `settlements`, `reconciliationReport`, `settleBatch`, and `settlementEvents` subscription.
- **Spring WebFlux & `WebClient` ([`ReactiveSettlementNotifierService.java`](settlement-service/src/main/java/com/banking/poc4/reactive/ReactiveSettlementNotifierService.java), [`SettlementController.java`](settlement-service/src/main/java/com/banking/poc4/api/SettlementController.java)):** Non-blocking clearing-house webhook dispatch (`.timeout(250ms)`, `Retry.backoff`, fallback) + live `/api/v1/settlements/reactive/stream` SSE.
- **Settlement Saga & Reconciliation ([`SettlementSagaService.java`](settlement-service/src/main/java/com/banking/poc4/service/SettlementSagaService.java)):** `runFinancialReconciliation()` & `architectureComparison()`.
- **Spring Batch 6, Elasticsearch, AWS Lambda & AWS EC2 ([`SettlementClearingBatchConfig.java`](settlement-service/src/main/java/com/banking/poc4/batch/SettlementClearingBatchConfig.java), [`Poc4AwsCloudService.java`](settlement-service/src/main/java/com/banking/poc4/cloud/Poc4AwsCloudService.java)):** 2-step `settlementClearingJob` (Chunk-oriented `<SettlementRecord, ElasticBankingDocument>` ES indexing into `poc4-settlements` + SSE emit -> Financial Reconciliation & AWS Lambda Function URL notify `/api/v1/settlements/batch/clearing`, `/lambda/clearing`, `/cloud/status`).
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** Pure React 19 Hooks (`.jsx`).

## 3. Build, Test & Deployment

```powershell
..\build.ps1 test -pl poc-4-settlement-platform/settlement-service -am
npm --prefix frontend run build
```

- **Tests:** [`Poc4SettlementTest.java`](settlement-service/src/test/java/com/banking/poc4/Poc4SettlementTest.java) verifies Narayana XA commit/rollback, Saga compensation, balanced reconciliation, **gRPC**, **GraphQL**, **WebFlux/`WebClient`**, **Spring Batch 6**, **Elasticsearch**, **AWS Lambda**, and **AWS EC2**.
- **Observability:** Grafana dashboard [`poc4-settlement.json`](../infrastructure/grafana/dashboards/poc4-settlement.json).
- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

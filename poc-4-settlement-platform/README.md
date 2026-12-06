# POC 4 — Distributed Transaction & Settlement Platform

**Ports:** Backend `:8084` (`settlement-service`) · Frontend `:3004` (`@banking/poc4-ui`)  
**API Gateway Route:** `/api/v1/settlements/**`, `/api/v1/reconciliation/**` -> `http://poc4-settlement:8084`

## 1. Business Objective & Architecture

Directly compares and implements three distributed consistency strategies in banking settlement:
1. **XA / JTA Two-Phase Commit (2PC)** via Narayana (`7.3.4.Final`) across two independent XA databases (`xa_settlement` and `xa_ledger`).
2. **Saga Orchestration (`POC4_SETTLEMENT`)** with reverse compensation across settlement records and ledger entries.
3. **Transactional Outbox + Financial Reconciliation** (`SettlementOutbox` + `runFinancialReconciliation()`).

```mermaid
flowchart TB
    subgraph XA["1. Narayana XA / 2PC (Strong ACID)"]
      TM[TransactionManager] --> DB1[(xa_settlement)]
      TM --> DB2[(xa_ledger)]
    end
    subgraph SAGA["2. Settlement Saga + Outbox (Eventual + Compensation)"]
      S1[RESERVE_FUNDS] --> S2[EXECUTE_SETTLEMENT + Outbox] --> S3[POST_LEDGER] --> S4[RECONCILE] --> S5[CONFIRM]
    end
```

## 2. Key Implemented Components

- **Real Narayana 2PC ([`TwoPhaseCommitCoordinator.java`](settlement-service/src/main/java/com/banking/poc4/xa/TwoPhaseCommitCoordinator.java)):** Enlists two `XAConnection`/`XAResource` instances, executes atomic two-phase commit (`tm.commit()`), and proves atomic rollback (`tm.rollback()`) across both DBs when resource 2 fails.
- **Settlement Saga & Reconciliation ([`SettlementSagaService.java`](settlement-service/src/main/java/com/banking/poc4/service/SettlementSagaService.java)):**
  - Steps: `RESERVE_FUNDS` (comp: `COMPENSATED`), `EXECUTE_SETTLEMENT` (`@Transactional` + `SettlementOutbox`), `POST_LEDGER` (comp: delete ledger entry), `RECONCILE` (supports `failReconcile`), `CONFIRM`.
  - `runFinancialReconciliation()` computes settled vs ledger totals (`ReconciliationReport(totalSettled, totalLedger, balanced)`).
  - `architectureComparison()` exposes trade-offs between `XA_2PC`, `SAGA`, and `OUTBOX`.
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** React 19 `useReducer` mode switcher (`XA_2PC` | `SAGA` | `OUTBOX`) + `useOptimistic` batch settlement list.

## 3. Build, Test & Deployment

```powershell
# Run POC 4 XA/2PC & Settlement Saga tests (JDK 21)
..\build.ps1 test -pl poc-4-settlement-platform/settlement-service -am

# Build pure React Hooks frontend (Vite)
npm --prefix frontend run build

# Helm deployment
helm upgrade --install poc4-service ..\infrastructure\helm\banking-service `
  -f ..\infrastructure\helm\banking-service\values-poc4.yaml `
  --namespace poc-4 --create-namespace
```

- **Tests:** [`Poc4SettlementTest.java`](settlement-service/src/test/java/com/banking/poc4/Poc4SettlementTest.java) tests Narayana XA rollback on partial failure, XA commit on success, Saga compensation on reconciliation mismatch, and balanced reconciliation reporting.
- **Observability:** Grafana dashboard [`poc4-settlement.json`](../infrastructure/grafana/dashboards/poc4-settlement.json).

- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

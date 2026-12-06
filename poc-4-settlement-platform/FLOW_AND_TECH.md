# POC 4 — Flow & Technology Breakdown (Distributed Transaction & Settlement Platform)

**Services:** `settlement-service` (`:8084`) · Frontend `@banking/poc4-ui` (`:3004`)

## 1. Step-by-Step Execution Flow

```mermaid
flowchart TB
    UI["POC 4 React Hooks UI (:3004)<br/>useReducer (XA_2PC / SAGA / OUTBOX) + useOptimistic"] --> HUB["Settlement Service (:8084)"]
    HUB -->|"Path A: Strong ACID"| XA["TwoPhaseCommitCoordinator (Narayana JTA)<br/>enlistResource(xa_settlement) + enlistResource(xa_ledger) -> tm.commit() / tm.rollback()"]
    HUB -->|"Path B: Eventual + Compensation"| SAGA["SettlementSagaService<br/>RESERVE_FUNDS -> EXECUTE_SETTLEMENT (+ Outbox) -> POST_LEDGER -> RECONCILE -> CONFIRM"]
    HUB -->|"Path C: Audit Check"| REC["runFinancialReconciliation()<br/>Compares SettlementRecord total vs SettlementLedgerEntry total"]
```

## 2. Technology Stack Used

| Layer | Technologies Implemented |
|---|---|
| **Distributed Transactions** | **Narayana JTA/XA (`7.3.4.Final`) Two-Phase Commit (2PC)** across dual `XAConnection`/`XAResource` databases (`xa_settlement`, `xa_ledger`) |
| **Saga & Outbox** | Shared `SagaOrchestrator` (reverse compensation on ledger & reservation), `SettlementOutbox` atomic write, `runFinancialReconciliation()` |
| **Backend & Persistence** | Java 21, Spring Boot 4.2.0 MVC + Data JPA, PostgreSQL / H2 (`JdbcDataSource` XA), `TransactionTemplate` |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useReducer`, `useOptimistic`, `useTransition`, `useCallback`), `BankingShell`, Vite 6 |
| **Observability & Deploy** | OpenTelemetry, Prometheus, Grafana (`poc4-settlement.json`), Docker, Helm (`values-poc4.yaml`), Istio, AWS EC2 (`poc4_settlement` DB + `/poc4/`) |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

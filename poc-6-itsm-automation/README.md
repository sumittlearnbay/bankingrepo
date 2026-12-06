# POC 6 — ITSM Automation & AIOps Platform

**Ports:** Backend `:8087` (`itsm-automation-service`) · Frontend `:3006` (`@banking/poc6-ui`)  
**API Gateway Route:** `/api/v1/incidents/**`, `/api/v1/aiops/**` -> `http://poc6-itsm:8087`

## 1. Business Objective & Saga Workflow

Automates incident detection, severity classification (`P1_CRITICAL` vs `P2_HIGH`), idempotent ServiceNow ticket creation, on-call team assignment, self-healing remediation, health verification, and manual escalation on verification failure (`POC6_ITSM_AUTOMATION`).

```mermaid
flowchart LR
    A[DETECT] --> B[CLASSIFY: P1/P2]
    B --> C[CREATE_INCIDENT via Camel ServiceNow]
    C --> D[ASSIGN_TEAM]
    D --> E[EXECUTE_RECOVERY]
    E --> F[VERIFY]
    F -->|OK| G[CLOSE]
    F -. failure .-> H[Compensate: ESCALATED_MANUAL]
```

### Saga Steps & Compensation ([`IncidentAutomationSagaService.java`](itsm-automation-service/src/main/java/com/banking/poc6/service/IncidentAutomationSagaService.java))
1. `DETECT` -> Ingests telemetry/alert signal (`HTTP_500_STORM`, `DB_POOL_EXHAUSTION`, `LATENCY_SPIKE`)
2. `CLASSIFY` -> Assigns `Severity.P1_CRITICAL` for HTTP 500 / DB pool exhaustion, `Severity.P2_HIGH` otherwise
3. `CREATE_INCIDENT` <-> `escalateManual` -> Calls Camel `direct:createServiceNowIncident`, persists `IncidentTicket`, or escalates to `IncidentStatus.ESCALATED_MANUAL` on downstream failure
4. `ASSIGN_TEAM` -> Routes to `SRE_ONCALL_TIER1` (P1) or `PLATFORM_OPS_TIER2` (P2)
5. `EXECUTE_RECOVERY` -> Transitions ticket to `IncidentStatus.RECOVERING`
6. `VERIFY` -> Checks health probe (`failVerification=true` triggers terminal failure & compensation)
7. `CLOSE` -> Marks ticket `IncidentStatus.CLOSED`

## 2. Key Implemented Features

- **Idempotent ServiceNow Camel Route ([`ServiceNowIntegrationRoutes.java`](itsm-automation-service/src/main/java/com/banking/poc6/camel/ServiceNowIntegrationRoutes.java)):** Deduplicates alerts by `alertFingerprint` header via `MemoryIdempotentRepository` and configures standard Camel DLQ (`log:poc6-itsm-dlq?level=ERROR`).
- **Persistent Audit Trail:** Uses shared `SagaOrchestrator` & `SagaAuditRepository` for deterministic restart recovery and audit history.
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** React 19 `useSyncExternalStore`, `useLayoutEffect`, `useEffectEvent`, `useEffect`, `useRef`, `useState` for live incident timeline updates.

## 3. Build, Test & Deployment

```powershell
# Run POC 6 ITSM automation & recovery tests (JDK 21)
..\build.ps1 test -pl poc-6-itsm-automation/itsm-automation-service -am

# Build pure React Hooks frontend (Vite)
npm --prefix frontend run build

# Helm deployment
helm upgrade --install poc6-service ..\infrastructure\helm\banking-service `
  -f ..\infrastructure\helm\banking-service\values-poc6.yaml `
  --namespace poc-6 --create-namespace
```

- **Tests:** [`Poc6ItsmTest.java`](itsm-automation-service/src/test/java/com/banking/poc6/Poc6ItsmTest.java) verifies P1/P2 classification, alert fingerprint deduplication, ServiceNow sysId generation, and manual escalation compensation + audit trail on verification failure.
- **Observability:** Grafana dashboard [`poc6-itsm.json`](../infrastructure/grafana/dashboards/poc6-itsm.json).

- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

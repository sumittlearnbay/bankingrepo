# POC 6 — Flow & Technology Breakdown (ITSM Automation & AIOps Platform)

**Services:** `itsm-automation-service` (`:8087`) · Frontend `@banking/poc6-ui` (`:3006`)

## 1. Step-by-Step Execution Flow

```mermaid
sequenceDiagram
    participant UI as POC 6 React Hooks UI (:3006)
    participant SAGA as IncidentAutomationSagaService (:8087)
    participant CAMEL as ServiceNowIntegrationRoutes
    participant DB as PostgreSQL / H2 (poc6_itsm)

    UI->>SAGA: Alert Signal (HTTP_500_STORM / DB_POOL_EXHAUSTION / LATENCY_SPIKE)
    SAGA->>SAGA: 1. DETECT -> 2. CLASSIFY (P1_CRITICAL vs P2_HIGH)
    SAGA->>CAMEL: 3. CREATE_INCIDENT -> direct:createServiceNowIncident (Idempotent on alertFingerprint)
    CAMEL-->>DB: Save IncidentTicket + ServiceNow sysId
    SAGA->>DB: 4. ASSIGN_TEAM (SRE_ONCALL_TIER1 / PLATFORM_OPS_TIER2)
    SAGA->>DB: 5. EXECUTE_RECOVERY (RECOVERING)
    SAGA->>SAGA: 6. VERIFY (health probe check)
    SAGA->>DB: 7. CLOSE (IncidentStatus.CLOSED)
    Note over SAGA,DB: If VERIFY fails -> compensate CREATE_INCIDENT -> IncidentStatus.ESCALATED_MANUAL + full audit trail
```

## 2. Technology Stack Used

| Layer | Technologies Implemented |
|---|---|
| **Automation & Saga** | Shared `SagaOrchestrator` (idempotent alert deduplication via `alertFingerprint`, deterministic reverse escalation, `SagaAuditRepository`) |
| **Integration & EIP** | **Apache Camel 4.24** (`ServiceNowIntegrationRoutes`, `MemoryIdempotentRepository`, standard DLQ `log:poc6-itsm-dlq`) |
| **Backend & Persistence** | Java 21, Spring Boot 4.2.0 MVC + Data JPA, PostgreSQL / H2 (`IncidentTicket`, `IncidentStatus`, `Severity`) |
| **Security & Observability** | RS256 JWT (`jwt-security`), OpenTelemetry, Prometheus, Grafana (`poc6-itsm.json`) |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useSyncExternalStore`, `useLayoutEffect`, `useEffectEvent`, `useEffect`, `useRef`, `useState`), `BankingShell`, Vite 6 |
| **Deployment** | Docker, Helm (`values-poc6.yaml`), Istio, AWS EC2 (`poc6_itsm` DB + `/poc6/`) |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

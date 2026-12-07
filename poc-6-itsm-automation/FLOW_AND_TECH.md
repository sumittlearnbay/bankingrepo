# POC 6 — Flow & Technology Breakdown (ITSM Automation & AIOps Platform)

**Services:** `itsm-automation-service` (`:8087` HTTP, `:9096` gRPC, `/graphql` GraphQL) · Frontend `@banking/poc6-ui` (`:3006`)

## 1. Step-by-Step Execution Flow

```mermaid
sequenceDiagram
    participant UI as POC 6 React Hooks UI (:3006)
    participant CTL as ItsmController (:8087) / GraphQL / gRPC (:9096)
    participant SAGA as IncidentAutomationSagaService
    participant CAMEL as ServiceNowIntegrationRoutes
    participant WC as ReactiveItsmNotifierService (WebFlux + WebClient)
    participant DB as PostgreSQL / H2 (poc6_itsm)

    UI->>CTL: POST /api/v1/incidents/alerts | GraphQL handleAlert | gRPC TriggerIncident
    CTL->>SAGA: 1. DETECT -> 2. CLASSIFY (P1_CRITICAL vs P2_HIGH)
    SAGA->>CAMEL: 3. CREATE_INCIDENT -> direct:createServiceNowIncident (Idempotent on alertFingerprint)
    CAMEL-->>DB: Save IncidentTicket + ServiceNow sysId
    SAGA->>DB: 4. ASSIGN_TEAM -> 5. EXECUTE_RECOVERY -> 6. VERIFY -> 7. CLOSE
    CTL->>WC: WebClient notify PagerDuty (250ms timeout + Retry.backoff + ESCALATED_FALLBACK)
    WC-->>UI: Emit IncidentStreamEvent via Sinks.Many -> GET /reactive/stream SSE & GraphQL incidentEvents
    Note over SAGA,DB: If VERIFY fails -> compensate CREATE_INCIDENT -> ESCALATED_MANUAL + SagaAuditRepository trail
```

## 2. Technology Stack Used

| Layer | Technologies Implemented |
|---|---|
| **Automation & Saga** | Shared `SagaOrchestrator` (idempotent alert deduplication via `alertFingerprint`, deterministic reverse escalation, `SagaAuditRepository`) |
| **APIs (REST, gRPC, GraphQL, WebFlux)** | Spring MVC + **gRPC** (`itsm_service.proto`, `ItsmGrpcServiceImpl` `:9096`), **GraphQL** (`schema.graphqls`, `ItsmGraphQlController` Query/Mutation/Subscription), **Spring WebFlux & `WebClient`** (`ReactiveItsmNotifierService` `Mono`/`Flux`/`Sinks.Many`/SSE) |
| **Integration & EIP** | **Apache Camel 4.24** (`ServiceNowIntegrationRoutes`, `MemoryIdempotentRepository`, standard DLQ `log:poc6-itsm-dlq`) |
| **Backend & Persistence** | Java 21, Spring Boot 4.2.0 MVC + Data JPA, PostgreSQL / H2 (`IncidentTicket`, `IncidentStatus`, `Severity`) |
| **Security & Observability** | RS256 JWT (`jwt-security`), OpenTelemetry, Prometheus, Grafana (`poc6-itsm.json`) |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useSyncExternalStore`, `useLayoutEffect`, `useEffectEvent`, `useEffect`, `useRef`, `useState`), `BankingShell`, Vite 6 |
| **Deployment** | Docker, Helm (`values-poc6.yaml`), Istio, AWS EC2 (`poc6_itsm` DB + `/poc6/`) |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

- **Reactor & Flux Repository Layer:** Uses `IncidentFluxRepository` (`JpaFluxRepository` / `FluxRepository`) and exposes `/api/v1/incidents/reactive/pipeline` covering `Mono.zip`, `Mono.when`, `Mono.firstWithValue`, `Flux.concat`, `Flux.merge`, `Flux.zip`, `flatMapMany`, `buffer`, `reduce`, and `Publisher.subscribe(Subscriber)` backpressure.

- **Circuit Breaker & Elasticsearch:** Downstream `WebClient` & indexing run inside Resilience4j Circuit Breaker `poc6-pagerduty-cb` (`GET/POST /api/v1/incidents/circuit-breaker`), indexing [`ElasticBankingDocument`](../shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/ElasticBankingDocument.java) into `poc6-incidents` with `multi_match` full-text search at `GET /api/v1/incidents/search?q=...` and local mirror fallback when ES is offline.

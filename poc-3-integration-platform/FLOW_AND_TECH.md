# POC 3 — Flow & Technology Breakdown (Enterprise Integration & Core Banking Middleware)

**Services:** `integration-hub-service` (`:8083` HTTP, `:9093` gRPC, `/graphql` GraphQL) · Frontend `@banking/poc3-ui` (`:3003`)

## 1. Step-by-Step Execution Flow

```mermaid
flowchart TB
    UI["POC 3 React Hooks UI (:3003)<br/>useImperativeHandle XML check + EventSource"] --> API["REST (:8083) / GraphQL (/graphql) / gRPC (:9093)"]
    API -->|"POST /reactive/dispatch"| WC["ReactivePartnerWebClientService<br/>WebClient Mono + Retry.max + DLQ Fallback"]
    WC -->|"Sinks.Many Flux SSE & GraphQL dispatchEvents"| UI
    API -->|"POST /execute / GraphQL / gRPC"| SAGA["IntegrationSagaService<br/>RECEIVE -> TRANSFORM -> VALIDATE -> ROUTE -> DELIVER -> CONFIRM"]
    SAGA --> CAMEL1["Camel direct:partnerInbound<br/>idempotentConsumer -> wireTap -> throttle -> filter -> validate -> choice -> marshal/unmarshal -> bean -> toD"]
    CAMEL1 -->|"Malformed XML"| DLQ["onException -> direct:dlqSink"]
    CAMEL2["Camel direct:batchPipeline<br/>doTry/doCatch/doFinally -> split/aggregate -> enrich -> multicast -> recipientList -> routingSlip -> dynamicRouter"] --> TARGET["direct:partnerTarget"]
```

## 2. Technology Stack Used

| Layer | Technologies Implemented |
|---|---|
| **Integration & EIP** | **Apache Camel 4.24 (all 28 required DSL EIPs)**, Camel Jackson, `MemoryIdempotentRepository`, **Spring Integration**, Dead Letter Channel |
| **APIs (REST, gRPC, GraphQL, WebFlux)** | Spring MVC + **gRPC** (`integration_service.proto`, `IntegrationGrpcServiceImpl` `:9093`), **GraphQL** (`schema.graphqls`, `IntegrationGraphQlController` Query/Mutation/Subscription), **Spring WebFlux & `WebClient`** (`ReactivePartnerWebClientService` `Mono`/`Flux`/`Sinks.Many`, SSE `/reactive/stream`) |
| **Backend & Persistence** | Java 21, Spring Boot 4.2.0, Spring Data JPA (PostgreSQL/H2), Shared `SagaOrchestrator` |
| **Security & Observability** | RS256 JWT + `@PreAuthorize`, OpenTelemetry, Prometheus, Grafana (`poc3-camel.json`) |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useImperativeHandle`, `forwardRef`, `useCallback`, `useEffect`, `useRef`, `useState`), `EventSource` SSE, Vite 6 |
| **Deployment** | Docker, Helm (`values-poc3.yaml`), Istio, AWS EC2 (`poc3_integration` DB + `/poc3/`) |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

- **Reactor & Flux Repository Layer:** Uses `IntegrationFluxRepository` (`JpaFluxRepository` / `FluxRepository`) and exposes `/api/v1/integration/reactive/pipeline` covering `Mono.zip`, `Mono.when`, `Mono.firstWithValue`, `Flux.concat`, `Flux.merge`, `Flux.zip`, `flatMapMany`, `buffer`, `reduce`, and `Publisher.subscribe(Subscriber)` backpressure.

- **Circuit Breaker & Elasticsearch:** Downstream `WebClient` & indexing run inside Resilience4j Circuit Breaker `poc3-partner-cb` (`GET/POST /api/v1/integration/circuit-breaker`), indexing [`ElasticBankingDocument`](../shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/ElasticBankingDocument.java) into `poc3-dispatches` with `multi_match` full-text search at `GET /api/v1/integration/search?q=...` and local mirror fallback when ES is offline.

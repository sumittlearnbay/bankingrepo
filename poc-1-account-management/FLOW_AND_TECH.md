# POC 1 — Flow & Technology Breakdown (Digital Banking & Account Management)

**Services:** `account-platform-service` (`:8081` HTTP, `:9091` gRPC, `/graphql` GraphQL) · Frontend `@banking/poc1-ui` (`:3001`)

## 1. Step-by-Step Execution Flow

```mermaid
sequenceDiagram
    participant UI as POC 1 React Hooks UI (:3001)
    participant GW as API Gateway WebFlux (:8080)
    participant API as REST (:8081) / GraphQL (/graphql) / gRPC (:9091)
    participant WC as ReactiveAccountKycService (WebFlux + WebClient)
    participant SAGA as OnboardingSagaService
    participant CAMEL as KycCamelRoutes (Semaphore=5)
    participant DB as PostgreSQL (poc1_account)

    UI->>GW: POST /api/v1/onboarding | POST /graphql | gRPC OnboardAccount
    GW->>API: Forward with RS256 JWT RBAC
    UI->>WC: GET /api/v1/onboarding/reactive/kyc-check -> WebClient Mono (timeout 250ms + Retry.backoff + fallback)
    API->>SAGA: startOrGet("POC1_ACCOUNT_ONBOARDING", idempotencyKey)
    SAGA->>DB: 1. CUSTOMER_REGISTRATION -> save CustomerEntity
    SAGA->>CAMEL: 2. KYC_VERIFICATION -> direct:kycVerify (Semaphore 5 permits)
    SAGA->>DB: 3. CREATE_ACCOUNT -> BankAccountEntity
    SAGA->>DB: 4. ACTIVATE_ACCOUNT -> AccountStatus.ACTIVE
    SAGA-->>API: 5. PUBLISH_ACCOUNT_EVENT -> emit via Sinks.Many (SSE + GraphQL Subscription)
    Note over SAGA,DB: On failure -> reverse compensation: CANCELLED_MANUAL_REVIEW & MANUAL_REVIEW
```

### Concurrent Balance Update Flow (`adjustBalanceSafely`)
1. `POST /api/v1/onboarding/accounts/{accountId}/credit` (`OPERATOR`/`ADMIN` only).
2. Acquires per-account `ReentrantLock` from `ConcurrentHashMap<String, ReentrantLock>` **outside** the database transaction boundary.
3. Executes `TransactionTemplate.execute(...)` inside the lock so concurrent virtual/platform threads serialize per account without lost updates.

## 2. Technology Stack Used

| Layer | Technologies Implemented |
|---|---|
| **Language & Runtime** | Java 21, Virtual Threads (`spring.threads.virtual.enabled=true`), Records |
| **APIs (REST, gRPC, GraphQL, WebFlux)** | Spring MVC + **gRPC** (`account_service.proto`, `AccountGrpcServiceImpl` `:9091`), **GraphQL** (`schema.graphqls`, `AccountGraphQlController` Query/Mutation/Subscription + GraphiQL), **Spring WebFlux & `WebClient`** (`ReactiveAccountKycService` `Mono`/`Flux`/`Sinks.Many`/SSE `/reactive/stream`) |
| **Backend & Persistence** | Spring Boot 4.2.0, Spring Data JPA (`@Version` optimistic locking + `Pageable` `/accounts/page`), Hibernate, Bean Validation + RFC 9457 `ProblemDetail`, Multipart KYC magic-byte upload (`/kyc-documents`), `TransactionTemplate`, PostgreSQL 17 (H2 for tests) |
| **Concurrency** | `ReentrantLock` (`ConcurrentHashMap` striped locks), `Semaphore(5, true)` for KYC rate control |
| **Integration & EIP** | Apache Camel 4.24 (`direct:kycVerify`, `BaseEnterpriseRouteBuilder`, DLQ `log:poc1-kyc-dlq`) |
| **Security & Saga** | Shared `jwt-security` (RS256 JWT + RBAC), `SagaOrchestrator` (idempotency, compensation, audit) |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useActionState`, `useId`, `useImperativeHandle`, `forwardRef`, `useLayoutEffect`, `useReducer`, `useCallback`, `useRef`, `useState`), Zustand 5 (`useSagaStore`), Vite 6 |
| **Observability & Deploy** | OpenTelemetry, Prometheus `/actuator/prometheus`, Grafana (`poc1-accounts.json`), Docker, Helm (`values-poc1.yaml`), Istio, AWS EC2 (`nginx-ec2.conf` `/poc1/`) |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

- **Reactor & Flux Repository Layer:** Uses `AccountFluxRepository` (`JpaFluxRepository` / `FluxRepository`) and exposes `/api/v1/onboarding/reactive/pipeline` covering `Mono.zip`, `Mono.when`, `Mono.firstWithValue`, `Flux.concat`, `Flux.merge`, `Flux.zip`, `flatMapMany`, `buffer`, `reduce`, and `Publisher.subscribe(Subscriber)` backpressure.

- **Circuit Breaker & Elasticsearch:** Downstream `WebClient` & indexing run inside Resilience4j Circuit Breaker `poc1-kyc-webclient` (`GET/POST /api/v1/onboarding/circuit-breaker`), indexing [`ElasticBankingDocument`](../shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/ElasticBankingDocument.java) into `poc1-accounts` with `multi_match` full-text search at `GET /api/v1/onboarding/search?q=...` and local mirror fallback when ES is offline.

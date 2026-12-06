# POC 1 — Digital Banking & Account Management

**Ports:** Backend `:8081` HTTP · `:9091` gRPC · `/graphql` GraphQL (`account-platform-service`) · Frontend `:3001` (`@banking/poc1-ui`)  
**API Gateway Route:** `/api/v1/accounts/**`, `/api/v1/customers/**`, `/api/v1/onboarding/**` -> `http://poc1-account:8081`

## 1. Business Objective & Saga Workflow

Handles end-to-end customer onboarding, KYC verification, bank account provisioning, account activation, and concurrent balance updates using the shared persistent Saga orchestrator (`POC1_ACCOUNT_ONBOARDING`).

```mermaid
sequenceDiagram
    participant UI as React 19 UI (:3001)
    participant API as AccountController / GraphQL / gRPC (:8081/:9091)
    participant SAGA as OnboardingSagaService
    participant CAMEL as KycCamelRoutes
    participant DB as PostgreSQL (poc1_account)

    UI->>API: POST /api/v1/onboarding | GraphQL onboardCustomer | gRPC OnboardAccount
    API->>SAGA: onboard(idempotencyKey, fullName, email, deposit, simulateFailure)
    SAGA->>DB: 1. CUSTOMER_REGISTRATION (save CustomerEntity)
    SAGA->>CAMEL: 2. KYC_VERIFICATION -> direct:kycVerify (Semaphore(5))
    CAMEL-->>SAGA: VERIFIED / REJECTED
    SAGA->>DB: 3. CREATE_ACCOUNT (BankAccountEntity)
    SAGA->>DB: 4. ACTIVATE_ACCOUNT (ACTIVE or failure)
    SAGA-->>SAGA: 5. PUBLISH_ACCOUNT_EVENT
    Note over SAGA,DB: On failure: reverse compensation sets CANCELLED_MANUAL_REVIEW & MANUAL_REVIEW
```

### Saga Steps & Compensations ([`OnboardingSagaService.java`](account-platform-service/src/main/java/com/banking/poc1/service/OnboardingSagaService.java))
1. `CUSTOMER_REGISTRATION` -> Compensation: marks customer `KycStatus.MANUAL_REVIEW`
2. `KYC_VERIFICATION` -> Routes via Apache Camel `direct:kycVerify` (`KycCamelRoutes`) guarded by a fair `Semaphore(5, true)` limiting concurrent KYC calls
3. `CREATE_ACCOUNT` -> Compensation: sets `AccountStatus.CANCELLED_MANUAL_REVIEW`
4. `ACTIVATE_ACCOUNT` -> Activates account (`AccountStatus.ACTIVE`), or simulates core banking activation failure (`failActivation=true`)
5. `PUBLISH_ACCOUNT_EVENT` -> Emits account activation event

## 2. Key Implemented Features

- **gRPC Service ([`account_service.proto`](account-platform-service/src/main/proto/account_service.proto), [`AccountGrpcServiceImpl.java`](account-platform-service/src/main/java/com/banking/poc1/grpc/AccountGrpcServiceImpl.java)):** Exposes `OnboardAccount` and `StreamAccountBalanceUpdates` on port `:9091`.
- **GraphQL API ([`schema.graphqls`](account-platform-service/src/main/resources/graphql/schema.graphqls), [`AccountGraphQlController.java`](account-platform-service/src/main/java/com/banking/poc1/graphql/AccountGraphQlController.java)):** `accounts`, `accountById` (`@QueryMapping`), `onboardCustomer` (`@MutationMapping`), and `accountEvents` (`@SubscriptionMapping`).
- **Spring WebFlux & `WebClient` ([`ReactiveAccountKycService.java`](account-platform-service/src/main/java/com/banking/poc1/reactive/ReactiveAccountKycService.java)):** Non-blocking KYC pre-check via `WebClient` (`.timeout(250ms)`, `Retry.backoff`, `.onErrorReturn` fallback) + live `Sinks.Many` `Flux` SSE (`/api/v1/onboarding/reactive/stream`).
- **Concurrency & Locking:** Per-account `ReentrantLock` (`ConcurrentHashMap<String, ReentrantLock>`) wraps `TransactionTemplate` in `adjustBalanceSafely(...)` *outside* the database transaction boundary.
- **Apache Camel & Virtual Threads:** [`KycCamelRoutes.java`](account-platform-service/src/main/java/com/banking/poc1/camel/KycCamelRoutes.java) + `spring.threads.virtual.enabled=true`.
- **JWT Security & RBAC:** Shared `jwt-security` resource server with `@PreAuthorize`.
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** Pure React 19 Hooks (`.jsx`).

## 3. REST, WebFlux, GraphQL & gRPC APIs

| Protocol | Endpoint / RPC | Roles / Mapping | Description |
|---|---|---|---|
| `REST POST` | `/api/v1/onboarding` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Starts idempotent `POC1_ACCOUNT_ONBOARDING` Saga |
| `REST GET` | `/api/v1/onboarding/accounts` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Lists provisioned accounts |
| `REST POST` | `/api/v1/onboarding/accounts/{accountId}/credit` | `OPERATOR`, `ADMIN` | `ReentrantLock` + `TransactionTemplate` credit |
| `WebClient GET` | `/api/v1/onboarding/reactive/kyc-check` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Non-blocking `Mono<KycExternalCheck>` KYC call |
| `WebFlux SSE` | `/api/v1/onboarding/reactive/stream` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Live `Flux<AccountStreamEvent>` (`text/event-stream`) |
| `GraphQL` | `/graphql` | `accounts`, `accountById`, `onboardCustomer`, `accountEvents` | Query, Mutation & Reactive Subscription |
| `gRPC` | `:9091` (`AccountGrpcService`) | `OnboardAccount`, `StreamAccountBalanceUpdates` | Protobuf RPC & server streaming |

## 4. Build, Test & Deployment

```powershell
..\build.ps1 test -pl poc-1-account-management/account-platform-service -am
npm --prefix frontend run build
```

- **Tests:** [`Poc1AccountTest.java`](account-platform-service/src/test/java/com/banking/poc1/Poc1AccountTest.java) verifies Saga compensation, 25 virtual-thread concurrent balance updates, REST RBAC, in-process **gRPC**, **GraphQL** `ExecutionGraphQlServiceTester`, and **WebFlux/`WebClient`** `StepVerifier`.
- **Observability:** Grafana dashboard [`poc1-accounts.json`](../infrastructure/grafana/dashboards/poc1-accounts.json).
- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

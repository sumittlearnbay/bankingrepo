# POC 1 — Flow & Technology Breakdown (Digital Banking & Account Management)

**Services:** `account-platform-service` (`:8081`) · Frontend `@banking/poc1-ui` (`:3001`)

## 1. Step-by-Step Execution Flow

```mermaid
sequenceDiagram
    participant UI as POC 1 React Hooks UI (:3001)
    participant GW as API Gateway WebFlux (:8080)
    participant CTL as AccountController (:8081)
    participant SAGA as OnboardingSagaService
    participant CAMEL as KycCamelRoutes
    participant DB as PostgreSQL (poc1_account)

    UI->>GW: POST /api/v1/onboarding (Axios JWT Interceptor)
    GW->>CTL: Forward with RBAC (@PreAuthorize CUSTOMER/OPERATOR/ADMIN)
    CTL->>SAGA: startOrGet("POC1_ACCOUNT_ONBOARDING", idempotencyKey)
    SAGA->>DB: 1. CUSTOMER_REGISTRATION -> save CustomerEntity
    SAGA->>CAMEL: 2. KYC_VERIFICATION -> direct:kycVerify (Semaphore 5 permits)
    CAMEL-->>SAGA: VERIFIED / REJECTED
    SAGA->>DB: 3. CREATE_ACCOUNT -> save BankAccountEntity
    SAGA->>DB: 4. ACTIVATE_ACCOUNT -> AccountStatus.ACTIVE
    SAGA-->>SAGA: 5. PUBLISH_ACCOUNT_EVENT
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
| **Backend & Persistence** | Spring Boot 4.2.0 (`spring-boot-starter-webmvc`), Spring Data JPA, Hibernate, Bean Validation, `TransactionTemplate`, PostgreSQL 17 (H2 for tests) |
| **Concurrency** | `ReentrantLock` (`ConcurrentHashMap` striped locks), `Semaphore(5, true)` for KYC rate control |
| **Integration & EIP** | Apache Camel 4.24 (`direct:kycVerify`, `BaseEnterpriseRouteBuilder`, DLQ `log:poc1-kyc-dlq`) |
| **Security & Saga** | Shared `jwt-security` (RS256 JWT + RBAC), `SagaOrchestrator` (idempotency, compensation, audit) |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useActionState`, `useId`, `useImperativeHandle`, `forwardRef`, `useLayoutEffect`, `useReducer`, `useCallback`, `useRef`, `useState`), Zustand 5 (`useSagaStore`), Vite 6 |
| **Observability & Deploy** | OpenTelemetry, Prometheus `/actuator/prometheus`, Grafana (`poc1-accounts.json`), Docker, Helm (`values-poc1.yaml`), Istio, AWS EC2 (`nginx-ec2.conf` `/poc1/`) |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

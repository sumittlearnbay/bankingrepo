# POC 1 — Digital Banking & Account Management

**Ports:** Backend `:8081` (`account-platform-service`) · Frontend `:3001` (`@banking/poc1-ui`)  
**API Gateway Route:** `/api/v1/accounts/**`, `/api/v1/customers/**`, `/api/v1/onboarding/**` -> `http://poc1-account:8081`

## 1. Business Objective & Saga Workflow

Handles end-to-end customer onboarding, KYC verification, bank account provisioning, account activation, and concurrent balance updates using the shared persistent Saga orchestrator (`POC1_ACCOUNT_ONBOARDING`).

```mermaid
sequenceDiagram
    participant UI as React 19 UI (:3001)
    participant API as AccountController (:8081)
    participant SAGA as OnboardingSagaService
    participant CAMEL as KycCamelRoutes
    participant DB as PostgreSQL (poc1_account)

    UI->>API: POST /api/v1/onboarding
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

- **Concurrency & Locking:** Per-account `ReentrantLock` (`ConcurrentHashMap<String, ReentrantLock>`) wraps `TransactionTemplate` in `adjustBalanceSafely(...)` *outside* the database transaction boundary to prevent lost updates under concurrent virtual/platform thread contention.
- **Java 21 Virtual Threads:** `spring.threads.virtual.enabled=true` in [`application.yml`](account-platform-service/src/main/resources/application.yml).
- **Apache Camel KYC Route:** [`KycCamelRoutes.java`](account-platform-service/src/main/java/com/banking/poc1/camel/KycCamelRoutes.java) extends `BaseEnterpriseRouteBuilder` with DLQ configuration (`log:poc1-kyc-dlq?level=ERROR`).
- **JWT Security & RBAC:** Shared `jwt-security` resource server with `@PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")` and `ADMIN`/`OPERATOR`-restricted balance credits.
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** React 19 `useActionState`, `useId`, `useImperativeHandle` + `forwardRef`, `useLayoutEffect`, `useReducer`, `useRef`, `useState`, plus `BankingShell` & Zustand `useSagaStore`.

## 3. REST API Endpoints ([`AccountController.java`](account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java))

| Method | Path | Roles | Description |
|---|---|---|---|
| `POST` | `/api/v1/onboarding` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Starts or returns idempotent `POC1_ACCOUNT_ONBOARDING` Saga |
| `GET` | `/api/v1/onboarding/accounts` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Lists provisioned `BankAccountEntity` accounts |
| `POST` | `/api/v1/onboarding/accounts/{accountId}/credit` | `OPERATOR`, `ADMIN` | Thread-safe balance adjustment using `ReentrantLock` + `TransactionTemplate` |

## 4. Build, Test & Deployment

```powershell
# Run POC 1 unit & integration tests (JDK 21)
..\build.ps1 test -pl poc-1-account-management/account-platform-service -am

# Build pure React Hooks frontend (Vite)
npm --prefix frontend run build

# Helm template / deployment
helm upgrade --install poc1-service ..\infrastructure\helm\banking-service `
  -f ..\infrastructure\helm\banking-service\values-poc1.yaml `
  --namespace poc-1 --create-namespace
```

- **Tests:** [`Poc1AccountTest.java`](account-platform-service/src/test/java/com/banking/poc1/Poc1AccountTest.java) verifies idempotent onboarding, reverse compensation on failure, and 20 concurrent thread updates ending at exact expected balance.
- **Observability:** Grafana dashboard [`poc1-accounts.json`](../infrastructure/grafana/dashboards/poc1-accounts.json), Prometheus `/actuator/prometheus`, OpenTelemetry tracing.

- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

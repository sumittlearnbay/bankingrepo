# POC 2 — Real-Time Payment & Transaction Platform

**Ports:** Backend `:8082` (`payment-platform-service`) · Frontend `:3002` (`@banking/poc2-ui`)  
**API Gateway Route:** `/api/v1/payments/**`, `/api/v1/transactions/**`, `/api/v1/ledger/**` -> `http://poc2-payment:8082`

## 1. Business Objective & Saga Workflow

Processes real-time wallet-to-wallet payments with idempotent initiation, fund reservation, debit/credit locking, double-entry ledger posting, and transactional outbox event persistence (`POC2_REALTIME_PAYMENT`).

```mermaid
flowchart LR
    A[INITIATE_PAYMENT] --> B[VALIDATE_REQUEST]
    B --> C[RESERVE_FUNDS]
    C --> D[DEBIT_SENDER]
    D --> E[CREDIT_RECEIVER]
    E --> F[UPDATE_LEDGER + OUTBOX]
    F --> G[CONFIRM_PAYMENT]
    F -. failure .-> R1[postReversalLedger]
    R1 --> R2[reverseReceiverCredit]
    R2 --> R3[refundSender]
    R3 --> R4[releaseReservation]
```

### Saga Steps & Compensations ([`PaymentSagaService.java`](payment-platform-service/src/main/java/com/banking/poc2/service/PaymentSagaService.java))
1. `INITIATE_PAYMENT` -> Creates `PaymentRecord` (`INITIATED`)
2. `VALIDATE_REQUEST` -> Validates positive amount & distinct sender/receiver
3. `RESERVE_FUNDS` <-> `releaseReservation` -> Moves amount from `availableBalance` to `reservedBalance` under per-wallet `ReentrantLock`
4. `DEBIT_SENDER` <-> `refundSender` -> Deducts `reservedBalance`
5. `CREDIT_RECEIVER` <-> `reverseReceiverCredit` -> Credits receiver `availableBalance`
6. `UPDATE_LEDGER` <-> `postReversalLedger` -> Writes `LedgerEntry` + `PaymentOutboxEvent` (`PENDING`), or records `AUDITABLE_REVERSAL` & `PaymentStatus.REVERSED` on failure
7. `CONFIRM_PAYMENT` -> Marks payment `PaymentStatus.SETTLED`

## 2. Key Implemented Features

- **Idempotency & Concurrency:** Idempotent `startOrGet` keyed by `idempotencyKey`; per-account `ReentrantLock` prevents double-spend races under parallel debit threads.
- **Transactional Outbox:** `PaymentOutboxEvent` persisted atomically alongside `LedgerEntry` inside `@Transactional`; `relayPendingOutbox()` publishes pending events (`PENDING` -> `PUBLISHED`).
- **Database & Virtual Threads:** PostgreSQL (`poc2_payment`) + `spring.threads.virtual.enabled=true` in [`application.yml`](payment-platform-service/src/main/resources/application.yml).
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** React 19 `useActionState`, `useOptimistic`, `useTransition`, `useSyncExternalStore`, `useEffectEvent`, `useEffect`, `useState`, plus `useAxiosInterceptor` from `@banking/shared-kit`.

- **Spring WebFlux & `WebClient` ([`ReactivePaymentClientAndStreamService.java`](payment-platform-service/src/main/java/com/banking/poc2/reactive/ReactivePaymentClientAndStreamService.java)):** Non-blocking `WebClient` pre-check against POC 5 Fraud Reactive (`:8088`) with `250ms` timeout, `Retry.backoff`, and reactive fallback, plus a `Sinks.Many` live payment SSE stream.

## 3. REST & Reactive API Endpoints ([`PaymentController.java`](payment-platform-service/src/main/java/com/banking/poc2/api/PaymentController.java))

| Method | Path | Roles | Description |
|---|---|---|---|
| `POST` | `/api/v1/payments` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Executes `POC2_REALTIME_PAYMENT` Saga (supports `failLedger` failure simulation) |
| `GET` | `/api/v1/payments/reactive/quote` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Non-blocking `WebClient` `Mono<PreCheckQuote>` pre-check |
| `GET` | `/api/v1/payments/reactive/stream` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Live reactive SSE `Flux<PaymentStreamEvent>` (`text/event-stream`) |

## 4. Build, Test & Deployment

```powershell
# Run POC 2 unit & integration tests (JDK 21)
..\build.ps1 test -pl poc-2-payment-platform/payment-platform-service -am

# Build pure React Hooks frontend (Vite)
npm --prefix frontend run build

# Helm deployment
helm upgrade --install poc2-service ..\infrastructure\helm\banking-service `
  -f ..\infrastructure\helm\banking-service\values-poc2.yaml `
  --namespace poc-2 --create-namespace
```

- **Tests:** [`Poc2PaymentTest.java`](payment-platform-service/src/test/java/com/banking/poc2/Poc2PaymentTest.java) verifies idempotency, concurrent debits without negative balances, full ledger reversal compensation on `failLedger=true`, and outbox relay recovery.
- **Observability:** Grafana dashboard [`poc2-payments.json`](../infrastructure/grafana/dashboards/poc2-payments.json), Prometheus `/actuator/prometheus`, OpenTelemetry.

- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

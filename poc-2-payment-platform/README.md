# POC 2 — Real-Time Payment & Transaction Platform

**Ports:** Backend `:8082` HTTP · `:9092` gRPC · `/graphql` GraphQL (`payment-platform-service`) · Frontend `:3002` (`@banking/poc2-ui`)  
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

- **gRPC Service ([`payment_service.proto`](payment-platform-service/src/main/proto/payment_service.proto), [`PaymentGrpcServiceImpl.java`](payment-platform-service/src/main/java/com/banking/poc2/grpc/PaymentGrpcServiceImpl.java)):** Exposes `InitiatePayment` and `StreamPayments` on port `:9092`.
- **GraphQL API ([`schema.graphqls`](payment-platform-service/src/main/resources/graphql/schema.graphqls), [`PaymentGraphQlController.java`](payment-platform-service/src/main/java/com/banking/poc2/graphql/PaymentGraphQlController.java)):** `wallets`, `walletById` (`@QueryMapping`), `executePayment` (`@MutationMapping`), and `paymentEvents` (`@SubscriptionMapping`).
- **Spring WebFlux & `WebClient` ([`ReactivePaymentClientAndStreamService.java`](payment-platform-service/src/main/java/com/banking/poc2/reactive/ReactivePaymentClientAndStreamService.java)):** Async pre-check risk/FX quote (`Mono`) + live SSE stream (`Flux<PaymentStreamEvent>`).
- **Idempotency, Concurrency & Outbox:** `ReentrantLock` double-spend prevention + `PaymentOutboxEvent` transactional outbox relay.
- **Spring Batch 6, Elasticsearch, AWS Lambda & AWS EC2 ([`PaymentReconciliationBatchConfig.java`](payment-platform-service/src/main/java/com/banking/poc2/batch/PaymentReconciliationBatchConfig.java), [`Poc2AwsCloudService.java`](payment-platform-service/src/main/java/com/banking/poc2/cloud/Poc2AwsCloudService.java)):** 3-step `paymentReconciliationJob` (Outbox Relay Tasklet -> Chunk-oriented `<PaymentOrder, ElasticBankingDocument>` ES bulk indexing into `poc2-payments` + SSE emit -> Resilience4j-protected AWS Lambda Function URL notify from EC2).
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** Pure React 19 Hooks (`.jsx`).

## 3. REST, WebFlux, GraphQL & gRPC APIs

| Protocol | Path / RPC | Roles / Mapping | Description |
|---|---|---|---|
| `REST POST` | `/api/v1/payments` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Executes idempotent payment Saga & emits SSE event |
| `WebClient GET` | `/api/v1/payments/reactive/quote` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Non-blocking `WebClient` pre-check (`Mono<PreCheckQuote>`) |
| `WebFlux SSE` | `/api/v1/payments/reactive/stream` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Live reactive SSE `Flux<PaymentStreamEvent>` (`text/event-stream`) |
| `GraphQL` | `/graphql` | `wallets`, `walletById`, `executePayment`, `paymentEvents` | Query, Mutation & Reactive Subscription |
| `gRPC` | `:9092` (`PaymentGrpcService`) | `InitiatePayment`, `StreamPayments` | Protobuf RPC & server streaming |
| `Spring Batch POST` | `/api/v1/payments/batch/reconcile` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Launches `paymentReconciliationJob` (Outbox + ES `poc2-payments` + Lambda) |
| `AWS Lambda POST` | `/api/v1/payments/lambda/notify` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Invokes `poc2-payment-reconcile-lambda` Function URL w/ `poc2-aws-lambda-cb` CB |
| `AWS EC2 GET` | `/api/v1/payments/cloud/status` | `CUSTOMER`, `OPERATOR`, `ADMIN` | Reports AWS EC2 deploy metadata, region, instance ID & Lambda CB state |

## 4. Build, Test & Deployment

```powershell
..\build.ps1 test -pl poc-2-payment-platform/payment-platform-service -am
npm --prefix frontend run build
```

- **Tests:** [`Poc2PaymentTest.java`](payment-platform-service/src/test/java/com/banking/poc2/Poc2PaymentTest.java) verifies idempotency, concurrent debits, ledger compensation, outbox relay, **gRPC**, **GraphQL**, and **WebFlux/`WebClient`** `StepVerifier`.
- **Observability:** Grafana dashboard [`poc2-payments.json`](../infrastructure/grafana/dashboards/poc2-payments.json).
- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

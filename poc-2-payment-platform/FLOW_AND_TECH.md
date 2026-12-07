# POC 2 — Flow & Technology Breakdown (Real-Time Payment & Transaction Platform)

**Services:** `payment-platform-service` (`:8082` HTTP, `:9092` gRPC, `/graphql` GraphQL) · Frontend `@banking/poc2-ui` (`:3002`)

## 1. Step-by-Step Execution Flow

```mermaid
sequenceDiagram
    participant UI as POC 2 React Hooks UI (:3002)
    participant CTL as PaymentController (:8082) / GraphQL / gRPC (:9092)
    participant WC as ReactivePaymentClientAndStreamService (WebClient)
    participant RX5 as POC 5 WebFlux (:8088)
    participant SAGA as PaymentSagaService
    participant DB as PostgreSQL (poc2_payment)

    UI->>CTL: GET /api/v1/payments/reactive/quote
    CTL->>WC: WebClient POST /api/v1/fraud/reactive/evaluate (250ms timeout + Retry.backoff)
    WC->>RX5: Non-blocking HTTP call (or WEBCLIENT_FALLBACK)
    UI->>CTL: POST /api/v1/payments | GraphQL executePayment | gRPC InitiatePayment
    CTL->>SAGA: executePayment(idempotencyKey, sender, receiver, amount)
    SAGA->>DB: 1. INITIATE_PAYMENT -> 2. VALIDATE_REQUEST
    SAGA->>DB: 3. RESERVE_FUNDS -> 4. DEBIT_SENDER -> 5. CREDIT_RECEIVER (ReentrantLock)
    SAGA->>DB: 6. @Transactional UPDATE_LEDGER + PaymentOutboxEvent (PENDING)
    SAGA->>DB: 7. CONFIRM_PAYMENT (SETTLED)
    CTL-->>UI: Emit PaymentStreamEvent via Sinks.Many (GET /reactive/stream SSE + GraphQL paymentEvents)
    Note over SAGA,DB: On ledger failure: postReversalLedger -> reverseReceiverCredit -> refundSender -> releaseReservation
```

## 2. Technology Stack Used

| Layer | Technologies Implemented |
|---|---|
| **APIs (REST, gRPC, GraphQL, WebFlux)** | Spring MVC + **gRPC** (`payment_service.proto`, `PaymentGrpcServiceImpl` `:9092`), **GraphQL** (`schema.graphqls`, `PaymentGraphQlController` Query/Mutation/Subscription), **Spring WebFlux & `WebClient`** (`Mono`, `Flux`, `Sinks.Many`, `Retry.backoff`, `onErrorReturn`, SSE `/reactive/stream`) |
| **Backend & Persistence** | Java 21 Virtual Threads, Spring Boot 4.2.0 + Data JPA (`WalletAccount.@Version` + `Pageable` `/payments/page`) + Validation + RFC 9457 `ProblemDetail`, PostgreSQL 17, Transactional Outbox (`PaymentOutboxEvent` + `relayPendingOutbox()`) |
| **Concurrency & Locking** | Per-wallet `ReentrantLock` preventing concurrent double-spend / negative balances |
| **Security & Saga** | RS256 JWT + `@PreAuthorize`, `SagaOrchestrator` with 4-stage reverse compensation |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useActionState`, `useOptimistic`, `useTransition`, `useSyncExternalStore`, `useEffectEvent`, `useCallback`, `useEffect`), `EventSource` SSE, Vite 6 |
| **Spring Batch 6 + AWS Lambda** | Spring Batch `6.1.0` (`PaymentReconciliationBatchConfig`: `paymentOutboxRelayStep` -> chunk `<PaymentOrder, ElasticBankingDocument>` -> `paymentAwsLambdaNotifyStep`) + `Poc2AwsCloudService` (`WebClient` -> Lambda Function URL via `poc2-aws-lambda-cb` CB) |
| **Observability & Deploy** | OpenTelemetry, Prometheus, Grafana (`poc2-payments.json`), Elasticsearch (`poc2-payments`), Docker, Helm (`values-poc2.yaml`), Istio, AWS EC2 + Lambda Terraform ([`lambda.tf`](../infrastructure/aws-ec2/terraform/lambda.tf)) |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

- **Reactor & Flux Repository Layer:** Uses `PaymentFluxRepository` (`JpaFluxRepository` / `FluxRepository`) and exposes `/api/v1/payments/reactive/pipeline` covering `Mono.zip`, `Mono.when`, `Mono.firstWithValue`, `Flux.concat`, `Flux.merge`, `Flux.zip`, `flatMapMany`, `buffer`, `reduce`, and `Publisher.subscribe(Subscriber)` backpressure.

- **Circuit Breaker & Elasticsearch:** Downstream `WebClient` & indexing run inside Resilience4j Circuit Breaker `poc2-fraud-precheck-cb` (`GET/POST /api/v1/payments/circuit-breaker`), indexing [`ElasticBankingDocument`](../shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/ElasticBankingDocument.java) into `poc2-payments` with `multi_match` full-text search at `GET /api/v1/payments/search?q=...` and local mirror fallback when ES is offline.

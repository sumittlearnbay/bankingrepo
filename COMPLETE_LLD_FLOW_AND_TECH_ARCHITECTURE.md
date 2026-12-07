# Enterprise Banking Suite — Complete LLD Architecture, Flows, Tech Rationale & JDK/Future Method Reference (All 6 Projects)

> **Single-File Architecture Blueprint** covering **POC 1 – POC 6**, **Shared Platform**, **Java 17/21 & `CompletableFuture`/Concurrency Labs**, **React 19 Pure Hooks UIs**, and **AWS EC2 / Kubernetes / Istio Deployment**.

---

## 1. Platform-Wide End-to-End Architecture & Request Flow

```mermaid
flowchart TB
    subgraph Client["1. Client Tier (Pure React 19 Hooks .jsx + Zustand 5)"]
      UI1["POC 1–6 UIs (:3001–:3006)<br/>useAuth, useAxiosInterceptor, EventSource SSE"]
    end

    subgraph Edge["2. Edge, Identity & Gateway"]
      NGINX["AWS EC2 Nginx (:80) / Istio Ingress<br/>SSE proxy_buffering off"]
      KC["Keycloak 26 (:8180)<br/>OIDC + RS256 JWKS"]
      GW["Spring Cloud Gateway WebFlux (:8080)<br/>Redis Rate Limiter + JWT Resource Server"]
    end

    subgraph Services["3. Six Business Microservices + Reactive Stream Service"]
      P1["POC 1: Account (:8081 | gRPC :9091 | GraphQL | WebFlux/WebClient)"]
      P2["POC 2: Payments (:8082 | gRPC :9092 | GraphQL | WebFlux/WebClient)"]
      P3["POC 3: Integration (:8083 | gRPC :9093 | GraphQL | WebFlux/WebClient + 28 EIPs)"]
      P4["POC 4: Settlement (:8084 | gRPC :9094 | GraphQL | WebFlux/WebClient + XA)"]
      P5["POC 5: Fraud (:8086 | gRPC :9095 | GraphQL | WebFlux/WebClient + KStreams)"]
      P5R["POC 5: Fraud WebFlux Netty (:8088 | Reactive Redis + WebClient)"]
      P6["POC 6: ITSM (:8087 | gRPC :9096 | GraphQL | WebFlux/WebClient)"]
    end

    subgraph Platform["4. Shared Platform Backbone"]
      SAGA["SagaOrchestrator + RecoveryManager<br/>TimeoutHandler (Virtual Threads + CompletableFuture)"]
      DATA["PostgreSQL 17 · Kafka KRaft 3.9 · Redis 7 (Lettuce Sync/Async/Reactive)"]
      OBS["OpenTelemetry -> Tempo (Traces) + Prometheus (Metrics) -> Grafana 11 (:3000)"]
    end

    UI1 -->|Auth Code + JWT| KC
    UI1 -->|HTTPS / HTTP / SSE| NGINX --> GW
    GW --> P1 & P2 & P3 & P4 & P5 & P5R & P6
    P1 & P2 & P3 & P4 & P5 & P6 --> SAGA --> DATA
    P1 & P2 & P3 & P4 & P5 & P5R & P6 --> OBS
```

---

## 2. Master JDK 17 / JDK 21 / `CompletableFuture` & Concurrency Methods Reference

Every JDK concurrency, `Future`/`CompletableFuture`, and Java 17/21 language API below is implemented and tested in `java-spring-lab`, `shared-platform`, or `poc-1`..`poc-6`:

| JDK Feature / Class | Exact Method(s) Used | Exact Module & File | Why Used (Architectural Rationale) |
|---|---|---|---|
| **`CompletableFuture` + `ExecutorService`** | `CompletableFuture.supplyAsync(supplier, vtExecutor)`, `.get(timeout.toMillis(), TimeUnit.MILLISECONDS)` | `shared-platform/saga-framework/.../SagaSupportComponents.java` (`TimeoutHandler.executeWithTimeout`) | Enforces per-step SLA timeouts for every Saga step across all 6 POCs on virtual threads without blocking fixed platform pools. |
| **`CompletableFuture` Fan-Out / Join** | `CompletableFuture.supplyAsync(..., vtExecutor).thenAccept(...)`, `CompletableFuture.allOf(futures).join()` | `java-spring-lab/java21-concurrency/.../ConcurrencyPrimitivesLab.java` (`parallelScoringWithCompletableFuture`) | Runs independent scoring tasks concurrently on virtual threads, aggregates scores into `AtomicLong`/`ConcurrentHashMap`, and joins cleanly. |
| **`CompletableFuture.runAsync` + `CountDownLatch`** | `CompletableFuture.runAsync(task, vt)`, `CompletableFuture.allOf(...).join()`, `latch.countDown()`, `latch.await()` | `poc-5-fraud-engine/.../FraudReviewSagaService.java` (`parallelRiskScore`) | Evaluates 3 fraud risk rules in parallel during the `SCORE` Saga step with deterministic latch + future completion synchronization. |
| **Java 21 Virtual Threads** | `Executors.newVirtualThreadPerTaskExecutor()`, `Thread.currentThread().isVirtual()`, `spring.threads.virtual.enabled=true` | `ConcurrencyPrimitivesLab`, `TimeoutHandler`, `FraudReviewSagaService`, POC 1 & POC 2 `application.yml` | Scales high-concurrency blocking I/O (JDBC, HTTP, sleep) cleanly without exhausting OS threads (vs fixed `Executors.newFixedThreadPool(8)`). |
| **`ReentrantLock`** | `lock.lock()`, `lock.unlock()`, `ConcurrentHashMap.computeIfAbsent(id, k -> new ReentrantLock())` | `OnboardingSagaService`, `PaymentSagaService`, `ConcurrencyPrimitivesLab.LockedAccountBalance` | Protects per-account/wallet balance updates **outside** DB transaction boundaries; preferred over `synchronized` on virtual threads to avoid carrier-thread pinning. |
| **`Semaphore`** | `new Semaphore(5, true)`, `semaphore.acquire()`, `semaphore.release()` | `poc-1/.../KycCamelRoutes.java`, `ConcurrencyPrimitivesLab.ScarceConnectionPoolGate` | Bounds concurrent access to scarce external KYC API / DB connection pools (rate/capacity protection — unlike `ReentrantLock`, allows `N` permits). |
| **Atomic & Concurrent Collections** | `AtomicInteger.incrementAndGet()`, `.accumulateAndGet(v, Math::max)`, `AtomicLong.addAndGet()`, `ConcurrentHashMap` | `ConcurrencyPrimitivesLab`, `FraudReviewSagaService`, `SagaOrchestrator`, `CopyOnWriteArrayList` in POC 3 | Lock-free counters and thread-safe Saga registries / audit collections with minimal contention. |
| **Java 21 `SequencedCollection` / `SequencedMap`** | `.getFirst()`, `.getLast()`, `.reversed()`, `.putFirst()`, `.putLast()` | `Java21LanguageLab.java`, `Poc6ItsmTest.java` | Deterministic ordered checkpoint & audit log traversal without fragile `list.get(list.size() - 1)` indexing. |
| **Java 21 `ScopedValue` & `StructuredTaskScope`** | `ScopedValue.where(TENANT_CONTEXT, id).call(...)`, `new StructuredTaskScope.ShutdownOnFailure()`, `scope.fork()`, `scope.join().throwIfFailed()` | `java-spring-lab/java21-concurrency/.../Java21LanguageLab.java` (`evaluateWithStructuredConcurrency`) | Propagates immutable tenant/trace context safely to forked virtual-thread subtasks without `ThreadLocal` leaks and cancels siblings automatically on first failure (`--enable-preview`). |
| **Java 17/21 `sealed`, `record`, Pattern `switch`** | `sealed interface ... permits ...`, compact `record` validation, `instanceof Type v`, `switch (event) { case Rec(var a, var b) when ... -> ... }` | `BankingDomain17.java`, `Java21LanguageLab.java`, `SagaModels.java`, all Controller DTOs | Exhaustive compile-time domain modeling, immutable DTOs, and guarded pattern matching with zero boilerplate. |
| **Java 17 Streams, `Optional`, Text Blocks** | `Collectors.teeing(...)`, `.stream().filter().toList()`, `Optional.ofNullable().filter().map()`, Java 17 triple-quoted text blocks `.formatted(...)` | `BankingDomain17.java`, `SettlementSagaService.runFinancialReconciliation()` | Single-pass aggregation (`teeing`), null-safe balance queries, and readable JSON/SQL payload templates. |
| **Lettuce `CompletionStage` (JDK Future bridge)** | `async().get(key)` returning `CompletionStage<String>` | `shared-platform/messaging/kafka-common/.../LettuceOperationsFacade.java` | Bridges Redis async I/O cleanly to Java `CompletableFuture` pipelines alongside sync and Reactor `Mono`/`Flux` APIs. |

---

## 3. Shared Platform LLD & Why Each Mechanism Is Used

### 3.1 Spring Proxy vs AspectJ `@Transactional` (`java-spring-lab/tx-proxy-vs-aspectj`)
- **Problem Solved:** Calling a `@Transactional(propagation = REQUIRES_NEW)` method via `this.innerMethod()` inside the same bean bypasses Spring AOP proxies (`AdviceMode.PROXY`), breaking audit log persistence when the outer transaction rolls back.
- **Implementation:**
  - `ProxyTxConfig` (`@EnableTransactionManagement(mode = AdviceMode.PROXY)`): Demonstrates self-invocation skipping `REQUIRES_NEW` so the audit row rolls back with the outer tx.
  - `AspectJTxConfig` (`@EnableTransactionManagement(mode = AdviceMode.ASPECTJ)` + `dev.aspectj:aspectj-maven-plugin` binary CTW weaving): Weaves transaction interception directly into bytecode so `this.innerMethod()` **still opens `REQUIRES_NEW`** and commits the audit row even when outer tx rolls back.

### 3.2 Reusable Saga Orchestrator (`shared-platform/saga-framework/saga-orchestrator`)

```mermaid
classDiagram
    class SagaOrchestrator {
        -Map~String, SagaDefinition~ definitions
        +registerDefinition(SagaDefinition)
        +startOrGet(type, idempotencyKey, payload, attrs) SagaInstance
        +recoverInterruptedSagas(attrs) int
        -executeWithRetry(instance, step, policy, ctx) StepResult
        -compensateFrom(instance, def, idx, attrs, reason) SagaInstance
    }
    class IdempotencyManager {
        +findExisting(idempotencyKey) Optional~SagaInstance~
    }
    class TimeoutHandler {
        -ExecutorService executor = newVirtualThreadPerTaskExecutor()
        +executeWithTimeout(SagaStep, SagaContext) StepResult
    }
    class DeadLetterHandler {
        +recordDeadLetter(instance, stepName, error)
    }
    class SagaInstance {
        +String sagaId
        +String sagaType
        +String idempotencyKey
        +SagaStatus status
        +int currentStepIndex
    }
    SagaOrchestrator --> IdempotencyManager
    SagaOrchestrator --> TimeoutHandler
    SagaOrchestrator --> DeadLetterHandler
    SagaOrchestrator --> SagaInstance
```

- **Why Used:** Long-running banking workflows span independent DBs, Camel routes, and HTTP services where holding 2PC locks hurts availability. Persistent `SagaInstance` + `SagaAuditEntry` + `SagaDeadLetter` guarantee crash recovery (`RecoveryManager`), idempotency, bounded SLA timeouts via `CompletableFuture` + Virtual Threads, and deterministic reverse compensation.

---

### 3.3 Multi-Protocol API Matrix Across All 6 POCs (REST + gRPC + GraphQL + WebFlux SSE + `WebClient`)

Every business POC (`poc-1` .. `poc-6`) implements **all four reactive & RPC paradigms** alongside REST:

| POC | gRPC Service & Port (`.proto`) | GraphQL Controller (`schema.graphqls` `/graphql`) | Spring WebFlux & `WebClient` Service |
|---|---|---|---|
| **POC 1** | `AccountGrpcServiceImpl` (`:9091`, `account_service.proto`: `OnboardAccount`, `StreamAccountBalanceUpdates`) | `AccountGraphQlController` (`accounts`, `accountById`, `onboardCustomer`, `accountEvents`) | `ReactiveAccountKycService` (`WebClient` KYC verify + `Sinks.Many` `/reactive/stream`) |
| **POC 2** | `PaymentGrpcServiceImpl` (`:9092`, `payment_service.proto`: `InitiatePayment`, `StreamPayments`) | `PaymentGraphQlController` (`wallets`, `walletById`, `executePayment`, `paymentEvents`) | `ReactivePaymentClientAndStreamService` (`WebClient` quote + `Sinks.Many` `/reactive/stream`) |
| **POC 3** | `IntegrationGrpcServiceImpl` (`:9093`, `integration_service.proto`: `DispatchPartnerMessage`, `StreamDispatches`) | `IntegrationGraphQlController` (`integrationStatus`, `executeIntegration`, `dispatchEvents`) | `ReactivePartnerWebClientService` (`WebClient` partner dispatch + `Sinks.Many` `/reactive/stream`) |
| **POC 4** | `SettlementGrpcServiceImpl` (`:9094`, `settlement_service.proto`: `ExecuteSettlement`, `GetReconciliation`) | `SettlementGraphQlController` (`settlements`, `reconciliationReport`, `settleBatch`, `settlementEvents`) | `ReactiveSettlementNotifierService` (`WebClient` clearing notify + `Sinks.Many` `/reactive/stream`) |
| **POC 5** | `FraudGrpcServiceImpl` (`:9095`, `fraud_service.proto`: `EvaluateFraud`, `StreamFraudAlerts`) | `FraudGraphQlController` (`fraudStatus`, `reviewTransaction`, `fraudAlertEvents`) | `ReactiveFraudBridgeService` (`:8086`) + Netty `ReactiveFraudScoringService` (`:8088` `Mono.zip` + `WebClient`) |
| **POC 6** | `ItsmGrpcServiceImpl` (`:9096`, `itsm_service.proto`: `TriggerIncident`, `StreamIncidents`) | `ItsmGraphQlController` (`incidents`, `incidentById`, `handleAlert`, `incidentEvents`) | `ReactiveItsmNotifierService` (`WebClient` PagerDuty dispatch + `Sinks.Many` `/reactive/stream`) |

### 3.4 Shared Resilience4j Circuit Breaker & Elasticsearch Matrix Across All 6 POCs + Gateway

| Component / POC | Resilience4j Circuit Breaker ID | Elasticsearch Index (`ElasticBankingDocument`) | Controller / Gateway Endpoints |
|---|---|---|---|
| **API Gateway (`:8080`)** | `poc1GatewayCb` .. `poc6GatewayCb`, `poc5ReactiveGatewayCb` | — (Routes + Edge Shield) | Gateway `CircuitBreaker` filter -> `forward:/fallback/{service}` (`503`) |
| **POC 1 (`:8081`)** | `poc1-kyc-webclient` + `elasticsearch-poc1-accounts` | `poc1-accounts` | `GET /api/v1/onboarding/search?q=`, `GET/POST /api/v1/onboarding/circuit-breaker` |
| **POC 2 (`:8082`)** | `poc2-fraud-precheck-cb` + `elasticsearch-poc2-payments` | `poc2-payments` | `GET /api/v1/payments/search?q=`, `GET/POST /api/v1/payments/circuit-breaker` |
| **POC 3 (`:8083`)** | `poc3-partner-cb` + `elasticsearch-poc3-dispatches` | `poc3-dispatches` | `GET /api/v1/integration/search?q=`, `GET/POST /api/v1/integration/circuit-breaker` |
| **POC 4 (`:8084`)** | `poc4-clearing-cb` + `elasticsearch-poc4-settlements` | `poc4-settlements` | `GET /api/v1/settlements/search?q=`, `GET/POST /api/v1/settlements/circuit-breaker` |
| **POC 5 (`:8086`)** | `poc5-fraud-reactive-cb` + `elasticsearch-poc5-fraud-cases` | `poc5-fraud-cases` | `GET /api/v1/fraud/search?q=`, `GET/POST /api/v1/fraud/circuit-breaker` |
| **POC 5 Reactive (`:8088`)** | `poc5-reactive-sanction-cb` + `elasticsearch-poc5-reactive-alerts` | `poc5-reactive-alerts` | `GET /api/v1/fraud/reactive/search?q=`, `GET/POST /api/v1/fraud/reactive/circuit-breaker` |
| **POC 6 (`:8087`)** | `poc6-pagerduty-cb` + `elasticsearch-poc6-incidents` | `poc6-incidents` | `GET /api/v1/incidents/search?q=`, `GET/POST /api/v1/incidents/circuit-breaker` |

- **Why Both?**
  - [`BankingCircuitBreakerService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/resilience/BankingCircuitBreakerService.java) wraps Reactor `Mono` streams via `CircuitBreakerOperator.of(cb)` and binds `TaggedCircuitBreakerMetrics` to Micrometer/Prometheus so downstream timeouts transition `CLOSED -> OPEN -> HALF_OPEN` automatically and return graceful fallbacks instead of cascading thread starvation.
  - [`BankingElasticSearchService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java) executes reactive `PUT /{index}/_doc/{id}` indexing and `POST /{index}/_search` (`multi_match` DSL across `title`, `content`, `entityType`, `status`, `attributes`) inside a Resilience4j Circuit Breaker, transparently falling back to an in-memory `ConcurrentHashMap` search mirror if Elasticsearch (`docker-compose.yml` `:9200`) is offline.
  - **Senior/Architect Interview Guide:** See **[INTERVIEW_130_SENIOR_ARCHITECT_QA.md](INTERVIEW_130_SENIOR_ARCHITECT_QA.md)** for all 130 scenario/React/Java questions mapped to exact classes and trade-offs across this repository.

- **Why Multi-Protocol in Every POC?**
  - **gRPC (Protobuf + HTTP/2):** Binary, schema-locked, low-latency inter-microservice RPC and server streaming (`StreamObserver<T>`) verified via `InProcessServerBuilder` / `InProcessChannelBuilder`.
  - **GraphQL (`spring-boot-starter-graphql`):** Strongly typed schema (`schema.graphqls`), exact field selection (`@QueryMapping`/`@MutationMapping`), and real-time push `@SubscriptionMapping` returning Reactor `Flux` verified via `ExecutionGraphQlServiceTester`.
  - **Spring WebFlux & `WebClient`:** Non-blocking downstream service calls (`WebClient.Builder` + `.timeout()` + `Retry.backoff`/`Retry.max` + `.onErrorReturn`/`.onErrorResume`) and backpressure-safe SSE `Flux` feeds (`Sinks.Many`) verified via `StepVerifier` + `ExchangeFunction`.
  - **`FluxRepository` / `JpaFluxRepository` + Full Reactor Operators (`POC 1` – `POC 6`):**
    - Shared [`FluxRepository`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/FluxRepository.java), [`JpaFluxRepository`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/JpaFluxRepository.java), and [`ReactiveOperatorsSupport`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java) let every POC's `*FluxRepository` (`AccountFluxRepository`, `PaymentFluxRepository`, `IntegrationFluxRepository`, `SettlementFluxRepository`, `FraudFluxRepository`, `IncidentFluxRepository`, plus `ReactiveFraudFluxRepository`) expose non-blocking `findByIdMono`, `findAllFlux`, `saveMono`, `saveAllFlux(Publisher)`, `countMono`, `deleteByIdMono`, and `subscribeAll(Subscriber)` on `Schedulers.boundedElastic()`.
    - Every POC's `Reactive*Service` + `/reactive/pipeline` endpoint exercises `Mono.just`/`empty`/`defer`/`fromCallable`/`zip`/`when`/`firstWithValue`/`flatMap`/`flatMapMany`/`filter`/`switchIfEmpty`/`defaultIfEmpty`, `Flux.concat`/`merge`/`zip`/`concatMap`/`buffer`/`reduce`/`distinct`/`take`, and manual `org.reactivestreams.Publisher.subscribe(Subscriber)` backpressure (`StepVerifier`-tested across all 6 POCs).

---

## 4. Per-Project LLD Architecture, Flow, Tech & Rationale (POC 1 – POC 6)

---

### POC 1 — Digital Banking & Account Management (`:8081` / `:3001`)

#### A. End-to-End Flow
```mermaid
sequenceDiagram
    participant UI as React 19 Hooks UI (:3001)
    participant API as AccountController (:8081)
    participant SAGA as OnboardingSagaService
    participant CAMEL as KycCamelRoutes (Semaphore=5)
    participant DB as PostgreSQL (poc1_account)

    UI->>API: POST /api/v1/onboarding (JWT Bearer)
    API->>SAGA: onboard(idempotencyKey, name, email, deposit, simulateFailure)
    SAGA->>DB: 1. CUSTOMER_REGISTRATION -> CustomerEntity (PENDING)
    SAGA->>CAMEL: 2. KYC_VERIFICATION -> direct:kycVerify
    CAMEL-->>SAGA: VERIFIED / REJECTED
    SAGA->>DB: 3. CREATE_ACCOUNT -> BankAccountEntity
    SAGA->>DB: 4. ACTIVATE_ACCOUNT -> AccountStatus.ACTIVE
    SAGA-->>SAGA: 5. PUBLISH_ACCOUNT_EVENT
    Note over SAGA,DB: On failure -> compensateAccount (CANCELLED_MANUAL_REVIEW) + compensateCustomer (MANUAL_REVIEW)
```

#### B. LLD Class Diagram
```mermaid
classDiagram
    class AccountController {
        +startOnboarding(OnboardRequest) SagaInstance
        +listAccounts() List~BankAccountEntity~
        +creditAccount(accountId, BalanceAdjustRequest) BigDecimal
    }
    class OnboardingSagaService {
        -ConcurrentHashMap~String, ReentrantLock~ accountLocks
        -TransactionTemplate transactionTemplate
        +onboard(...) SagaInstance
        +adjustBalanceSafely(accountId, delta) BigDecimal
    }
    class KycCamelRoutes {
        -Semaphore kycPermits = new Semaphore(5, true)
        +configure()
    }
    class CustomerEntity {
        +String customerId
        +KycStatus kycStatus
    }
    class BankAccountEntity {
        +String accountId
        +BigDecimal balance
        +AccountStatus status
        +Long version (@Version)
    }
    AccountController --> OnboardingSagaService
    OnboardingSagaService --> KycCamelRoutes : ProducerTemplate
    OnboardingSagaService --> CustomerEntity
    OnboardingSagaService --> BankAccountEntity
```

#### C. Tech Used, Why Used & JDK Methods
- **Backend Tech:** Java 21 Virtual Threads, Spring Boot 4.2.0 MVC + Data JPA + Validation, **gRPC (`account_service.proto`, `AccountGrpcServiceImpl` `:9091`)**, **GraphQL (`schema.graphqls`, `AccountGraphQlController`)**, **WebFlux & `WebClient` (`ReactiveAccountKycService` + `/reactive/stream` SSE)**, RS256 JWT (`@PreAuthorize`), Apache Camel 4.24 (`BaseEnterpriseRouteBuilder` + DLQ), PostgreSQL 17.
- **Why Used:**
  - *Per-account `ReentrantLock` wrapping `TransactionTemplate` (outside tx):* Prevents lost-update race conditions when 20+ virtual threads credit the same account simultaneously (acquiring lock *inside* `@Transactional` would read stale MVCC snapshots before commit).
  - *Fair `Semaphore(5, true)` on KYC Camel route:* Protects external KYC providers from thread storms under virtual-thread concurrency.
- **Frontend Tech (Pure React 19 Hooks `.jsx`):** `useActionState`, `useId`, `useImperativeHandle` + `forwardRef`, `useLayoutEffect`, `useReducer`, `useCallback`, `useRef`, `useState`, Zustand `useSagaStore`.
- **JDK Methods:** `Executors.newVirtualThreadPerTaskExecutor()`, `ReentrantLock.lock()/unlock()`, `Semaphore.acquire()/release()`, `ConcurrentHashMap.computeIfAbsent()`, `UUID.randomUUID()`.

---

### POC 2 — Real-Time Payment & Transaction Platform (`:8082` / `:3002`)

#### A. End-to-End Flow
```mermaid
sequenceDiagram
    participant UI as React 19 Hooks UI (:3002)
    participant CTL as PaymentController (:8082)
    participant WC as ReactivePaymentClientAndStreamService
    participant RX5 as POC 5 WebFlux (:8088)
    participant SAGA as PaymentSagaService
    participant DB as PostgreSQL (poc2_payment)

    UI->>CTL: GET /api/v1/payments/reactive/quote
    CTL->>WC: WebClient POST /api/v1/fraud/reactive/evaluate (250ms + Retry.backoff)
    WC->>RX5: Non-blocking HTTP Pre-Check (or WEBCLIENT_FALLBACK)
    UI->>CTL: POST /api/v1/payments
    CTL->>SAGA: executePayment(idempotencyKey, sender, receiver, amount)
    SAGA->>DB: 1. INITIATE -> 2. VALIDATE -> 3. RESERVE_FUNDS (ReentrantLock)
    SAGA->>DB: 4. DEBIT_SENDER -> 5. CREDIT_RECEIVER (ReentrantLock)
    SAGA->>DB: 6. @Transactional UPDATE_LEDGER + PaymentOutboxEvent (PENDING)
    SAGA->>DB: 7. CONFIRM_PAYMENT (SETTLED)
    CTL-->>UI: Sinks.Many emit -> GET /reactive/stream (Flux SSE)
    Note over SAGA,DB: Ledger failure reverses: postReversalLedger -> reverseReceiverCredit -> refundSender -> releaseReservation
```

#### B. LLD Class Diagram
```mermaid
classDiagram
    class PaymentController {
        +initiate(PaymentRequest) SagaInstance
        +reactiveQuote(sender, amount) Mono~PreCheckQuote~
        +streamPayments() Flux~PaymentStreamEvent~
    }
    class ReactivePaymentClientAndStreamService {
        -WebClient webClient
        -Sinks.Many~PaymentStreamEvent~ paymentSink
        +evaluatePreCheckWithWebClient(sender, amount, ExchangeFunction) Mono~PreCheckQuote~
        +emitPaymentEvent(PaymentStreamEvent)
        +streamPayments() Flux~PaymentStreamEvent~
    }
    class PaymentSagaService {
        -ConcurrentHashMap~String, ReentrantLock~ walletLocks
        +executePayment(...) SagaInstance
        +relayPendingOutbox() int
    }
    class WalletAccount { +BigDecimal availableBalance +BigDecimal reservedBalance }
    class PaymentOrder { +PaymentStatus status }
    class LedgerEntry { +String entryType +BigDecimal amount }
    class PaymentOutboxEvent { +OutboxStatus status }
    PaymentController --> ReactivePaymentClientAndStreamService
    PaymentController --> PaymentSagaService
    PaymentSagaService --> WalletAccount
    PaymentSagaService --> PaymentOrder
    PaymentSagaService --> LedgerEntry
    PaymentSagaService --> PaymentOutboxEvent
```

#### C. Tech Used, Why Used & JDK Methods
- **Backend Tech:** Java 21 Virtual Threads, **gRPC (`payment_service.proto`, `PaymentGrpcServiceImpl` `:9092`)**, **GraphQL (`schema.graphqls`, `PaymentGraphQlController`)**, **Spring WebFlux & `WebClient` (`Mono`, `Flux`, `Sinks.Many`, `Retry.backoff`)**, **Spring Batch `6.1.0` (`PaymentReconciliationBatchConfig`: Outbox Relay + ES `poc2-payments` Chunk Writer + AWS Lambda Notify)**, **AWS Lambda & EC2 (`Poc2AwsCloudService`)**, Spring Boot 4.2.0 MVC + Data JPA, Transactional Outbox, `ReentrantLock`, PostgreSQL 17.
- **Why Used:**
  - *Split Reserve → Debit → Credit Saga:* Prevents negative wallet balances under concurrent virtual-thread debits and allows clean step-by-step monetary reversal if downstream ledger fails.
  - *Transactional Outbox (`PaymentOutboxEvent`):* Guarantees atomic DB ledger write + Kafka/event relay without dual-write inconsistency.
  - *WebFlux `WebClient` + SSE `Sinks.Many`:* Non-blocking pre-check calls to POC 5 (`250ms` timeout + backoff retry + fallback) and real-time browser SSE streaming without holding servlet threads.
- **Frontend Tech (Pure React 19 Hooks `.jsx`):** `useActionState`, `useOptimistic`, `useTransition`, `useSyncExternalStore`, `useEffectEvent`, `useCallback`, `useEffect`, `EventSource` SSE.
- **JDK Methods:** `ReentrantLock`, `ConcurrentHashMap.computeIfAbsent()`, `CountDownLatch` + `Executors.newVirtualThreadPerTaskExecutor()` (verified in concurrent debit storm test), `BigDecimal` arithmetic.

---

### POC 3 — Enterprise Integration & Core Banking Middleware (`:8083` / `:3003`)

#### A. End-to-End Flow
```mermaid
flowchart TB
    UI["React 19 Hooks UI (:3003)<br/>useImperativeHandle XML check + EventSource"] --> CTL["IntegrationController (:8083)"]
    CTL -->|"POST /reactive/dispatch"| WC["ReactivePartnerWebClientService<br/>WebClient Mono + Retry.max + DLQ Fallback"]
    WC -->|"Sinks.Many Flux SSE"| UI
    CTL -->|"POST /execute"| SAGA["IntegrationSagaService<br/>RECEIVE -> TRANSFORM -> VALIDATE -> ROUTE -> DELIVER -> CONFIRM"]
    SAGA --> C1["Camel direct:partnerInbound<br/>idempotentConsumer -> wireTap -> throttle -> filter -> validate -> choice -> marshal/unmarshal -> bean -> toD"]
    C1 -->|Malformed XML| DLQ["onException -> direct:dlqSink"]
    C2["Camel direct:batchPipeline<br/>doTry/doCatch/doFinally -> split/aggregate -> enrich -> multicast -> recipientList -> routingSlip -> dynamicRouter"] --> TGT["direct:partnerTarget"]
```

#### B. LLD Class Diagram
```mermaid
classDiagram
    class IntegrationController {
        +execute(IntegrationRequest) SagaInstance
        +dispatchReactive(PartnerDispatchRequest) Mono~PartnerDispatchAck~
        +streamDispatches() Flux~PartnerDispatchAck~
    }
    class ReactivePartnerWebClientService {
        -WebClient webClient
        -Sinks.Many~PartnerDispatchAck~ dispatchSink
        +dispatchReactive(req, ExchangeFunction) Mono~PartnerDispatchAck~
        +streamDispatches() Flux~PartnerDispatchAck~
    }
    class EnterpriseEipRoutes {
        +AggregationStrategy concatStrategy
        +configure()
    }
    class IntegrationSagaService {
        +executeIntegration(...) SagaInstance
    }
    IntegrationController --> IntegrationSagaService
    IntegrationController --> ReactivePartnerWebClientService
    IntegrationSagaService --> EnterpriseEipRoutes : ProducerTemplate
```

#### C. Tech Used, Why Used & JDK Methods
- **Backend Tech:** Java 21, **Apache Camel 4.24 (all 28 DSL EIPs + Jackson)**, Spring Integration, **gRPC (`integration_service.proto`, `IntegrationGrpcServiceImpl` `:9093`)**, **GraphQL (`schema.graphqls`, `IntegrationGraphQlController`)**, **Spring WebFlux & `WebClient` (`Mono`, `Flux`, `Sinks.Many`)**, Data JPA (PostgreSQL/H2), RS256 JWT.
- **Why Used:**
  - *Apache Camel 28-EIP Pipelines:* Separates partner protocol quirks (XML/JSON, throttling, splitting/aggregating FX rates, wire-tapping, dynamic routing, DLQ) from core business logic.
  - *`doTry`/`doCatch`/`doFinally` split into `direct:` sub-routes:* Keeps Camel exception boundaries deterministic after `multicast()` / `dynamicRouter()`.
  - *WebFlux `WebClient` with `onErrorResume`:* Guarantees partner HTTP timeouts fall back into `QUEUED_DLQ_FALLBACK` and stream live acks via SSE.
- **Frontend Tech (Pure React 19 Hooks `.jsx`):** `useImperativeHandle`, `forwardRef`, `useCallback`, `useEffect`, `useRef`, `useState`, `EventSource` SSE.
- **JDK Methods:** `CopyOnWriteArrayList`, `ConcurrentHashMap`, `UUID.randomUUID()`, Java Records (`PartnerDispatchRequest`, `PartnerDispatchAck`, `IntegrationRequest`).

---

### POC 4 — Distributed Transaction & Settlement Platform (`:8084` / `:3004`)

#### A. End-to-End Flow
```mermaid
flowchart TB
    UI["React 19 Hooks UI (:3004)<br/>useReducer (XA_2PC / SAGA / OUTBOX) + useOptimistic"] --> HUB["POC 4 Settlement Platform (:8084)"]
    HUB -->|"Option 1: Strong ACID 2PC"| XA["TwoPhaseCommitCoordinator (Narayana JTA)<br/>tm.begin() -> enlist(xa_settlement) -> enlist(xa_ledger) -> tm.commit() / tm.rollback()"]
    HUB -->|"Option 2: High-Availability Saga + Outbox"| SAGA["SettlementSagaService<br/>RESERVE_FUNDS -> EXECUTE_SETTLEMENT (+ SettlementOutbox) -> POST_LEDGER -> RECONCILE -> CONFIRM"]
    HUB -->|"Option 3: Ledger Audit"| REC["runFinancialReconciliation()<br/>Stream.reduce(SETTLED) == Stream.reduce(LEDGER)"]
```

#### B. LLD Class Diagram
```mermaid
classDiagram
    class TwoPhaseCommitCoordinator {
        -JdbcDataSource settlementXaDs
        -JdbcDataSource ledgerXaDs
        +executeXaTwoPhaseCommit(batchId, amount, failSecond)
        +existsInSettlementXa(batchId) boolean
        +existsInLedgerXa(batchId) boolean
    }
    class SettlementSagaService {
        +settle(idempotencyKey, settlementId, amount, failReconcile) SagaInstance
        +runFinancialReconciliation() ReconciliationReport
        +architectureComparison() Map
    }
    class SettlementRecord { +String settlementId +BigDecimal amount +SettlementState state }
    class SettlementLedgerEntry { +String settlementId +BigDecimal postedAmount }
    class SettlementOutbox { +String settlementId +boolean published }
    SettlementSagaService --> SettlementRecord
    SettlementSagaService --> SettlementLedgerEntry
    SettlementSagaService --> SettlementOutbox
```

#### C. Tech Used, Why Used & JDK Methods
- **Backend Tech:** Java 21, **Narayana JTA/XA (`7.3.4.Final`) Two-Phase Commit**, **gRPC (`settlement_service.proto`, `SettlementGrpcServiceImpl` `:9094`)**, **GraphQL (`schema.graphqls`, `SettlementGraphQlController`)**, **Spring WebFlux & `WebClient` (`ReactiveSettlementNotifierService` + `SettlementController` `/reactive/stream`)**, **Spring Batch `6.1.0` (`SettlementClearingBatchConfig`: ES `poc4-settlements` Chunk Writer + Reconcile & AWS Lambda Notify)**, **AWS Lambda & EC2 (`Poc4AwsCloudService`)**, Transactional Outbox, Shared `SagaOrchestrator`, Spring Data JPA (PostgreSQL/H2).
- **Why Used:**
  - *Side-by-side XA 2PC vs Saga vs Outbox:* Demonstrates why XA (`tm.commit()`/`rollback()` keeping JDBC connections open until `tx.delistResource(..., TMSUCCESS)`) provides strong ACID across 2 XA DBs at the cost of blocking locks, whereas Saga + Outbox scales across independent microservices.
  - *`runFinancialReconciliation()`:* Continuously verifies eventual consistency between settled amounts and posted ledger amounts.
- **Frontend Tech (Pure React 19 Hooks `.jsx`):** `useReducer`, `useOptimistic`, `useTransition`, `useCallback`, `BankingShell`.
- **JDK Methods:** `Stream.filter().map().reduce(BigDecimal.ZERO, BigDecimal::add)`, `ConcurrentHashMap`, `Map.of()`, Java Records (`ReconciliationReport`).

---

### POC 5 — Real-Time Fraud Detection & Risk Engine (`:8086`, `:8088` / `:3005`)

#### A. End-to-End Flow
```mermaid
flowchart LR
    K_IN["Kafka: fraud-transactions-in (KStream)"] --> TOPO["FraudStreamsTopology (:8086)<br/>leftJoin KTable + 60s Tumbling Window (10s Grace)"]
    K_KT["Kafka: customer-risk-profiles (KTable)"] --> TOPO
    TOPO -->|"count >= 3"| K_OUT["Kafka: fraud-alerts-out"]
    K_OUT --> SAGA["FraudReviewSagaService<br/>DETECT -> SCORE (VirtualThreads + CountDownLatch + CompletableFuture) -> HOLD -> REVIEW -> DECISION"]
    REQ["POST /api/v1/fraud/reactive/evaluate"] --> RX["ReactiveFraudController (:8088 WebFlux Netty)"]
    RX -->|"Mono.zip (4 parallel signals)"| SCORE["ReactiveFraudScoringService<br/>Amount + Geo + ReactiveRedis + WebClient Watchlist"]
    SCORE -->|"Sinks.Many -> GET /reactive/stream"| UI["React 19 Hooks UI (:3005)<br/>useDeferredValue + EventSource SSE"]
```

#### B. LLD Class Diagram
```mermaid
classDiagram
    class FraudStreamsTopology {
        +buildTopology() Topology
    }
    class FraudReviewSagaService {
        -parallelRiskScore(SagaContext) StepResult
        +reviewTransaction(idempotencyKey, accountId, analystRejected, attrs) SagaInstance
    }
    class ReactiveFraudController {
        +evaluate(Mono~FraudEvaluationRequest~) Mono~FraudAlertEvent~
        +streamLiveAlerts() Flux~FraudAlertEvent~
    }
    class ReactiveSecurityAndRouterConfig {
        +reactiveSecurityFilterChain(ServerHttpSecurity) SecurityWebFilterChain
        +reactiveFraudWebClient(WebClient.Builder) WebClient
        +reactiveFraudRouter(ReactiveFraudScoringService) RouterFunction
    }
    class ReactiveFraudScoringService {
        -Sinks.Many~FraudAlertEvent~ alertSink
        -ReactiveStringRedisTemplate reactiveRedis
        -WebClient webClient
        +evaluateTransaction(req, ExchangeFunction) Mono~FraudAlertEvent~
        +streamAlerts() Flux~FraudAlertEvent~
    }
    ReactiveFraudController --> ReactiveFraudScoringService
    ReactiveSecurityAndRouterConfig --> ReactiveFraudScoringService
```

#### C. Tech Used, Why Used & JDK Methods
- **Backend Tech:** Java 21 Virtual Threads, **Apache Kafka Streams (`KStream`, `KTable`, `TimeWindows.ofSizeAndGrace(60s, 10s)`)**, **gRPC (`fraud_service.proto`, `FraudGrpcServiceImpl` `:9095`)**, **GraphQL (`schema.graphqls`, `FraudGraphQlController`)**, **Spring WebFlux & `WebClient` (`ReactiveFraudBridgeService` on `:8086` + dedicated Netty `ReactiveFraudScoringService` `:8088` w/ `RouterFunction`, `Mono.zip`, `Flux`, `Sinks.Many`)**, Reactive Redis (`ReactiveStringRedisTemplate` via Lettuce), `@EnableWebFluxSecurity` + `@EnableReactiveMethodSecurity`.
- **Why Used:**
  - *Kafka Streams Window + 10s Grace:* Captures out-of-order/late-arriving mobile payment events accurately within 60-second velocity windows.
  - *Virtual-Thread + `CompletableFuture.allOf` + `CountDownLatch` in `FraudReviewSagaService`:* Runs independent fraud rules concurrently without thread-pool starvation.
  - *Dedicated WebFlux Netty Service (`:8088`):* Combines 4 non-blocking signals (`Mono.zip` of amount, geo, reactive Redis velocity, and `WebClient` watchlist lookup with timeouts/fallbacks) and pushes alerts over backpressured SSE.
- **Frontend Tech (Pure React 19 Hooks `.jsx`):** `useDeferredValue`, `useTransition`, `useMemo`, `useEffectEvent`, `useEffect`, custom `useDebounce`, `EventSource` SSE.
- **JDK Methods:** `Executors.newVirtualThreadPerTaskExecutor()`, `CompletableFuture.runAsync(..., vt)`, `CompletableFuture.allOf(...).join()`, `CountDownLatch`, `AtomicInteger.addAndGet()`, Java Records (`FraudEvaluationRequest`, `FraudAlertEvent`).

---

### POC 6 — ITSM Automation & AIOps Platform (`:8087` / `:3006`)

#### A. End-to-End Flow
```mermaid
sequenceDiagram
    participant UI as React 19 Hooks UI (:3006)
    participant SAGA as IncidentAutomationSagaService (:8087)
    participant CAMEL as ServiceNowIntegrationRoutes
    participant DB as PostgreSQL / H2 (poc6_itsm)

    UI->>SAGA: Alert Signal (HTTP_500_STORM / DB_POOL_EXHAUSTION / LATENCY_SPIKE)
    SAGA->>SAGA: 1. DETECT -> 2. CLASSIFY (P1_CRITICAL / P2_HIGH)
    SAGA->>CAMEL: 3. CREATE_INCIDENT -> direct:createServiceNowIncident (Idempotent fingerprint)
    CAMEL-->>DB: Persist IncidentTicket + ServiceNow sysId
    SAGA->>DB: 4. ASSIGN_TEAM (SRE_ONCALL_TIER1 / PLATFORM_OPS_TIER2)
    SAGA->>DB: 5. EXECUTE_RECOVERY (RECOVERING)
    SAGA->>SAGA: 6. VERIFY (health probe check)
    SAGA->>DB: 7. CLOSE (CLOSED)
    Note over SAGA,DB: VERIFY failure -> compensate CREATE_INCIDENT (ESCALATED_MANUAL) + SagaAuditRepository trail
```

#### B. LLD Class Diagram
```mermaid
classDiagram
    class IncidentAutomationSagaService {
        +handleAlert(fingerprint, signalType, failVerification) SagaInstance
    }
    class ServiceNowIntegrationRoutes {
        +configure()
    }
    class IncidentTicket {
        +String incidentId
        +String alertFingerprint
        +Severity severity
        +IncidentStatus status
        +String assignedTeam
        +String serviceNowSysId
    }
    IncidentAutomationSagaService --> ServiceNowIntegrationRoutes : ProducerTemplate
    IncidentAutomationSagaService --> IncidentTicket
```

#### C. Tech Used, Why Used & JDK Methods
- **Backend Tech:** Java 21, Spring Boot 4.2.0 MVC + Data JPA (PostgreSQL/H2), **gRPC (`itsm_service.proto`, `ItsmGrpcServiceImpl` `:9096`)**, **GraphQL (`schema.graphqls`, `ItsmGraphQlController`)**, **Spring WebFlux & `WebClient` (`ReactiveItsmNotifierService` + `ItsmController` `/reactive/stream`)**, **Apache Camel 4.24 (`MemoryIdempotentRepository` + DLQ)**, Shared `SagaOrchestrator` & `SagaAuditRepository`, RS256 JWT.
- **Why Used:**
  - *Alert Fingerprint Idempotency (Saga + Camel):* Prevents alert storms (e.g., repeated HTTP 500 probes) from creating duplicate ServiceNow tickets.
  - *Verification Failure Compensation (`ESCALATED_MANUAL`):* Ensures failed self-healing never silently marks an outage closed — automatically escalates to on-call humans with a full persisted audit log.
- **Frontend Tech (Pure React 19 Hooks `.jsx`):** `useSyncExternalStore`, `useLayoutEffect`, `useEffectEvent`, `useEffect`, `useRef`, `useState`, `BankingShell`.
- **JDK Methods:** `ConcurrentHashMap`, `SequencedCollection.getFirst()` (in `Poc6ItsmTest`), `UUID.randomUUID()`.

---

## 5. Pure React 19 Hooks + Zustand 5 UI Architecture (Zero TypeScript)

> **Full UI & Hooks LLD Blueprint:** See [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md), [shared-platform/frontend/shared-kit/UI_AND_HOOKS.md](shared-platform/frontend/shared-kit/UI_AND_HOOKS.md), and per-POC guides: [POC 1 UI](poc-1-account-management/frontend/UI_AND_HOOKS.md) · [POC 2 UI](poc-2-payment-platform/frontend/UI_AND_HOOKS.md) · [POC 3 UI](poc-3-integration-platform/frontend/UI_AND_HOOKS.md) · [POC 4 UI](poc-4-settlement-platform/frontend/UI_AND_HOOKS.md) · [POC 5 UI](poc-5-fraud-engine/frontend/UI_AND_HOOKS.md) · [POC 6 UI](poc-6-itsm-automation/frontend/UI_AND_HOOKS.md).

- **Shared Package (`shared-platform/frontend/shared-kit/`):**
  - [stores.js](shared-platform/frontend/shared-kit/src/stores.js): Exercises all 6 Zustand 5 middlewares — `useAuthStore` (`persist` + `devtools` + `subscribeWithSelector`), `useSagaStore` (`immer` + `devtools` + `combine`), and `useAuditEventStore` (`redux` + `devtools`).
  - [hooks.js](shared-platform/frontend/shared-kit/src/hooks.js): Provides 16 reusable hooks plus `refreshAccessTokenSingleFlight` (401 single-flight retry inside `useAxiosInterceptor`), `AbortController` request cancellation in `useApi`, and `sanitizeSafeUrl` URL XSS guard.
  - [BankingShell.jsx](shared-platform/frontend/shared-kit/src/BankingShell.jsx): Common header/auth layout with `BankingErrorBoundary`, `React.lazy` + `<Suspense>` `LazySagaTimeline`, `sanitizeSafeUrl` doc links, and `useId`.
- **POC 1–6 Frontends (`poc-*/frontend/src/App.jsx` & `main.jsx`):** Pure `.jsx` with Vite 6 (`esbuild: { jsx: 'automatic' }`) covering `useActionState`, `useOptimistic`, `useTransition`, `useDeferredValue`, `useSyncExternalStore`, `useImperativeHandle`, `useLayoutEffect`, `useReducer`, `useEffectEvent`, and live `EventSource` SSE streams.

---

## 6. Deployment LLD: AWS EC2, Docker Compose, Kubernetes, Helm & Istio

All deployment artifacts live centrally under `infrastructure/` and `scripts/` so all 6 POCs share standardized containers, Kubernetes charts, Istio mesh policies, and AWS EC2 automation:

| Layer | Exact File / Folder Location | What It Defines |
| :--- | :--- | :--- |
| **Kubernetes Namespaces & Storage** | [infrastructure/kubernetes/namespaces-and-storage.yaml](infrastructure/kubernetes/namespaces-and-storage.yaml) | `poc-1` through `poc-6` namespaces (`istio-injection: enabled`) + PVCs |
| **Helm Chart & Per-POC Values** | [infrastructure/helm/banking-service/Chart.yaml](infrastructure/helm/banking-service/Chart.yaml), `templates/` (`deployment.yaml`, `service.yaml`, `hpa.yaml`, `configmap.yaml`, `secret.yaml`), `values-poc1.yaml`–`values-poc6.yaml`, `values-poc5-reactive.yaml` | Reusable K8s workloads + autoscaling (`HPA`) for all 6 POCs & reactive stream |
| **K8s One-Command Deploy** | [scripts/deploy-helm-all.ps1](scripts/deploy-helm-all.ps1) | Applies namespaces, Istio mesh policies, and `helm upgrade --install` across POC 1–6 |
| **Istio Service Mesh** | [infrastructure/istio/banking-mesh-policies.yaml](infrastructure/istio/banking-mesh-policies.yaml), [infrastructure/istio/poc2-to-poc6-mesh.yaml](infrastructure/istio/poc2-to-poc6-mesh.yaml) | `STRICT` mTLS, Canary traffic splitting, and fault injection |
| **Docker & Compose** | [infrastructure/docker/Dockerfile.service](infrastructure/docker/Dockerfile.service), [.dockerignore](.dockerignore), [infrastructure/compose/docker-compose.yml](infrastructure/compose/docker-compose.yml), [infrastructure/compose/docker-compose.services.yml](infrastructure/compose/docker-compose.services.yml) | Multi-stage Java 21 build + backing infra + all 6 POCs (HTTP `8081`–`8088` & gRPC `9091`–`9096`) |
| **AWS EC2 + Terraform + Nginx** | [infrastructure/aws-ec2/README.md](infrastructure/aws-ec2/README.md), [terraform/main.tf](infrastructure/aws-ec2/terraform/main.tf), [lambda.tf](infrastructure/aws-ec2/terraform/lambda.tf), [variables.tf](infrastructure/aws-ec2/terraform/variables.tf), [outputs.tf](infrastructure/aws-ec2/terraform/outputs.tf), [user-data-ec2.sh](infrastructure/aws-ec2/user-data-ec2.sh), [deploy-ec2.ps1](infrastructure/aws-ec2/deploy-ec2.ps1), [deploy-ec2.sh](infrastructure/aws-ec2/deploy-ec2.sh), [docker-compose.ec2.yml](infrastructure/aws-ec2/docker-compose.ec2.yml), [nginx-ec2.conf](infrastructure/aws-ec2/nginx-ec2.conf) | `t3.xlarge` EC2 provisioning (`40 GB gp3`, SG ports `22`, `80`, `8080-8088`, `3000-3006`), AWS Lambda Java 21 Function URLs (`poc2` & `poc4`), `4 GB` swap + Node/Docker setup, `/poc1/`–`/poc6/` UI routing & `/api/` SSE proxy (`proxy_buffering off`) for **POC 1–6** |
| **AWS Lambda Java 21 Module** | [infrastructure/aws-lambda/pom.xml](infrastructure/aws-lambda/pom.xml), [BankingLambdaHandler.java](infrastructure/aws-lambda/src/main/java/com/banking/lambda/BankingLambdaHandler.java) | Shared serverless `RequestHandler` (`banking-aws-lambda-1.0.0-SNAPSHOT.jar`) deployed by `lambda.tf` & invoked by POC 2/4 Spring Batch 6 jobs |

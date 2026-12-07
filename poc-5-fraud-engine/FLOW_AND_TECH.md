# POC 5 — Flow & Technology Breakdown (Real-Time Fraud Detection & Risk Engine)

**Services:**
- `fraud-engine-service` (`:8086` HTTP, `:9095` gRPC, `/graphql` GraphQL) — Kafka Streams + Virtual-Thread Fraud Review Saga + gRPC/GraphQL/WebClient
- `fraud-reactive-stream-service` (`:8088`) — Spring WebFlux Netty Reactive Scoring & SSE
- Frontend `@banking/poc5-ui` (`:3005`)

## 1. Step-by-Step Execution Flow

```mermaid
flowchart LR
    T_IN["Kafka: fraud-transactions-in (KStream)"] --> TOPO["FraudStreamsTopology (:8086)<br/>leftJoin KTable + 60s Tumbling Window (10s Grace)"]
    T_PROF["Kafka: customer-risk-profiles (KTable)"] --> TOPO
    TOPO -->|"count >= 3"| T_OUT["Kafka: fraud-alerts-out"]
    T_OUT --> SAGA["FraudReviewSagaService / GraphQL / gRPC (:9095)<br/>DETECT -> SCORE (VirtualThreads + CountDownLatch + CompletableFuture) -> HOLD -> REVIEW -> DECISION"]
    SAGA --> BRIDGE["ReactiveFraudBridgeService (WebClient -> :8088 + Sinks.Many SSE)"]
    CLIENT["API Gateway / Client"] -->|"POST /api/v1/fraud/reactive/evaluate"| RX["WebFlux ReactiveFraudController (:8088)"]
    RX -->|"Mono.zip"| REDIS["ReactiveStringRedisTemplate (Lettuce)"]
    RX -->|"Mono.zip"| WC["WebClient Sanction Enrichment"]
    RX -->|"Sinks.Many -> GET /reactive/stream SSE"| UI["POC 5 React Hooks UI (:3005)"]
```

## 2. Technology Stack Used

| Layer | Technologies Implemented |
|---|---|
| **Stream Processing** | **Apache Kafka Streams (`KStream`, `KTable`, `TimeWindows.ofSizeAndGrace(60s, 10s)`, `TopologyTestDriver`)** |
| **APIs (REST, gRPC, GraphQL, WebFlux)** | **gRPC** (`fraud_service.proto`, `FraudGrpcServiceImpl` `:9095`), **GraphQL** (`schema.graphqls`, `FraudGraphQlController` Query/Mutation/Subscription), **Spring WebFlux Netty (`:8088`) & `ReactiveFraudBridgeService` (`:8086`)** (`RouterFunction`, `WebClient` + `Mono.zip` + `Retry` + `Sinks.Many` SSE) |
| **Caching & Concurrency** | Reactive Redis (`ReactiveStringRedisTemplate` via Lettuce), Java 21 `Executors.newVirtualThreadPerTaskExecutor()`, `CountDownLatch`, `CompletableFuture.allOf` |
| **Security & Saga** | `@EnableWebFluxSecurity` + `@EnableReactiveMethodSecurity` + RS256 JWT; `FraudReviewSagaService` with analyst rejection compensation |
| **Frontend (Pure React Hooks)** | React 19 `.jsx` (`useDeferredValue`, `useTransition`, `useMemo`, `useEffectEvent`, `useEffect`, custom `useDebounce`), live `EventSource` SSE |
| **Observability & Deploy** | OpenTelemetry, Prometheus, Grafana (`poc5-fraud.json`), Docker, Helm (`values-poc5.yaml` & `values-poc5-reactive.yaml`), Istio, AWS EC2 |

- **UI & React Hooks Architecture:** See [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) and [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](../COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md).

- **Reactor & Flux Repository Layer:** Uses `FraudFluxRepository & ReactiveFraudFluxRepository` (`JpaFluxRepository` / `FluxRepository`) and exposes `/api/v1/fraud/reactive/pipeline` covering `Mono.zip`, `Mono.when`, `Mono.firstWithValue`, `Flux.concat`, `Flux.merge`, `Flux.zip`, `flatMapMany`, `buffer`, `reduce`, and `Publisher.subscribe(Subscriber)` backpressure.

- **Circuit Breaker & Elasticsearch:** Downstream `WebClient` & indexing run inside Resilience4j Circuit Breaker `poc5-fraud-reactive-cb` / `poc5-reactive-sanction-cb` (`GET/POST /api/v1/fraud` & `/api/v1/fraud/reactive/circuit-breaker`), indexing [`ElasticBankingDocument`](../shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/ElasticBankingDocument.java) into `poc5-fraud-cases` / `poc5-reactive-alerts` with `multi_match` full-text search at `GET /api/v1/fraud` & `/api/v1/fraud/reactive/search?q=...` and local mirror fallback when ES is offline.

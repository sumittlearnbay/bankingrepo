# POC 5 — Real-Time Fraud Detection & Risk Engine (Kafka Streams + WebFlux + gRPC + GraphQL)

**Ports:**
- `:8086` HTTP · `:9095` gRPC · `/graphql` GraphQL (`fraud-engine-service`) — Kafka Streams + Virtual-Thread Saga + gRPC + GraphQL + `WebClient` bridge
- `:8088` (`fraud-reactive-stream-service`) — Dedicated **Spring WebFlux Netty Reactive** non-blocking fraud scoring & live SSE stream
- `:3005` (`@banking/poc5-ui`) — React 19 UI consuming live SSE alerts & concurrent filters

**API Gateway Routes:**
- `/api/v1/fraud/reactive/**` -> `http://poc5-fraud-reactive:8088`
- `/api/v1/fraud/**`, `/api/v1/risk/**` -> `http://poc5-fraud:8086`

## 1. Key Implemented Services

### A. `fraud-engine-service` (`:8086` HTTP / `:9095` gRPC / `/graphql`)
- **Kafka Streams Topology ([`FraudStreamsTopology.java`](fraud-engine-service/src/main/java/com/banking/poc5/streams/FraudStreamsTopology.java)):** `KStream` left-joined with `KTable` (`customer-risk-profiles`) over 60s tumbling windows with 10s grace period (`HIGH_VELOCITY_ALERT`).
- **Fraud Review Saga ([`FraudReviewSagaService.java`](fraud-engine-service/src/main/java/com/banking/poc5/service/FraudReviewSagaService.java)):** `DETECT -> SCORE (VirtualThreads + CountDownLatch + CompletableFuture.allOf) -> HOLD -> REVIEW -> DECISION`.
- **gRPC ([`fraud_service.proto`](fraud-engine-service/src/main/proto/fraud_service.proto), [`FraudGrpcServiceImpl.java`](fraud-engine-service/src/main/java/com/banking/poc5/grpc/FraudGrpcServiceImpl.java)):** `EvaluateFraud` & `StreamFraudAlerts` on `:9095`.
- **GraphQL ([`schema.graphqls`](fraud-engine-service/src/main/resources/graphql/schema.graphqls), [`FraudGraphQlController.java`](fraud-engine-service/src/main/java/com/banking/poc5/graphql/FraudGraphQlController.java)):** `fraudStatus`, `reviewTransaction`, `fraudAlertEvents`.
- **WebFlux & `WebClient` ([`ReactiveFraudBridgeService.java`](fraud-engine-service/src/main/java/com/banking/poc5/reactive/ReactiveFraudBridgeService.java), [`FraudController.java`](fraud-engine-service/src/main/java/com/banking/poc5/api/FraudController.java)):** Bridges scoring to `:8088` via non-blocking `WebClient` with fallback & streams SSE alerts.

### B. `fraud-reactive-stream-service` (`:8088` — Spring WebFlux Netty)
- [`ReactiveFraudScoringService.java`](fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/service/ReactiveFraudScoringService.java): Parallel `Mono.zip` over amount, geo, `ReactiveStringRedisTemplate`, and `WebClient` watchlist enrichment + `Sinks.Many` SSE.
- [`ReactiveSecurityAndRouterConfig.java`](fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/config/ReactiveSecurityAndRouterConfig.java): Functional `RouterFunction` + reactive JWT resource server.

## 2. Build, Test & Deployment

```powershell
..\build.ps1 test -pl poc-5-fraud-engine/fraud-engine-service,poc-5-fraud-engine/fraud-reactive-stream-service -am
npm --prefix frontend run build
```

- **Tests:** [`Poc5FraudTest.java`](fraud-engine-service/src/test/java/com/banking/poc5/Poc5FraudTest.java) & [`Poc5ReactiveFraudTest.java`](fraud-reactive-stream-service/src/test/java/com/banking/poc5/reactive/Poc5ReactiveFraudTest.java).
- **Observability:** Grafana dashboard [`poc5-fraud.json`](../infrastructure/grafana/dashboards/poc5-fraud.json).
- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

# POC 5 — Real-Time Fraud Detection & Risk Engine (Kafka Streams + WebFlux Reactive)

**Ports:**
- `:8086` (`fraud-engine-service`) — Kafka Streams topology + Virtual-Thread Fraud Review Saga
- `:8088` (`fraud-reactive-stream-service`) — **Spring WebFlux Netty Reactive** non-blocking fraud scoring & live SSE stream
- `:3005` (`@banking/poc5-ui`) — React 19 UI consuming live SSE alerts & concurrent filters

**API Gateway Routes:**
- `/api/v1/fraud/reactive/**` -> `http://poc5-fraud-reactive:8088`
- `/api/v1/fraud/**`, `/api/v1/risk/**` -> `http://poc5-fraud:8086`

## 1. Architecture Overview

```mermaid
flowchart LR
    K_IN[(fraud-transactions-in)] --> KS[FraudStreamsTopology :8086]
    KT[(customer-risk-profiles KTable)] --> KS
    KS -->|60s Tumbling + 10s Grace| K_OUT[(fraud-alerts-out)]
    KS --> SAGA[FraudReviewSagaService: Virtual Threads + CountDownLatch]
    UI[React 19 UI :3005] -->|EventSource SSE| RX[WebFlux ReactiveFraudController :8088]
    RX -->|Mono.zip + Retry| REDIS[(Reactive Redis)]
```

## 2. Key Implemented Services

### A. `fraud-engine-service` (`:8086`)
- **Kafka Streams Topology ([`FraudStreamsTopology.java`](fraud-engine-service/src/main/java/com/banking/poc5/streams/FraudStreamsTopology.java)):**
  - Joins `KStream` (`fraud-transactions-in`) with `KTable` (`customer-risk-profiles` / `risk-profile-store`)
  - Aggregates transaction velocity using `TimeWindows.ofSizeAndGrace(Duration.ofSeconds(60), Duration.ofSeconds(10))` for late/out-of-order events (`tx-velocity-window-store`)
  - Emits `HIGH_VELOCITY_ALERT` to `fraud-alerts-out` when `count >= 3`
- **Fraud Review Saga ([`FraudReviewSagaService.java`](fraud-engine-service/src/main/java/com/banking/poc5/service/FraudReviewSagaService.java)):**
  - Steps: `DETECT` -> `SCORE` (parallel rules on `Executors.newVirtualThreadPerTaskExecutor()` + `CountDownLatch` + `CompletableFuture.allOf`) -> `HOLD` (comp: releases hold) -> `REVIEW` (supports `analystRejected`) -> `DECISION`

### B. `fraud-reactive-stream-service` (`:8088` — Spring WebFlux)
- **Reactive Scoring & SSE ([`ReactiveFraudScoringService.java`](fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/service/ReactiveFraudScoringService.java)):**
  - Non-blocking `Mono.zip` combining amount risk, geo risk, and `ReactiveStringRedisTemplate` velocity lookup with `.timeout(120ms)`, `Retry.max(1)`, and `.onErrorReturn(10)` fallback
  - Multicast `Sinks.Many<FraudAlertEvent>` backpressure buffer powering SSE stream
- **Controllers & Functional Router ([`ReactiveFraudController.java`](fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/api/ReactiveFraudController.java), [`ReactiveSecurityAndRouterConfig.java`](fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/config/ReactiveSecurityAndRouterConfig.java)):**
  - `POST /api/v1/fraud/reactive/evaluate` (`Mono<FraudAlertEvent>`)
  - `GET /api/v1/fraud/reactive/stream` (`Flux<FraudAlertEvent>` as `text/event-stream`)
  - Functional `RouterFunction` at `GET /api/v1/fraud/reactive/health-router`
  - Reactive JWT resource server via `@EnableWebFluxSecurity` & `@EnableReactiveMethodSecurity`

### C. Frontend ([`App.jsx`](frontend/src/App.jsx))
- React 19 `useDeferredValue`, `useTransition`, `useMemo`, `useEffectEvent`, `useEffect`, custom `useDebounce` from `@banking/shared-kit`, and live `EventSource('/api/v1/fraud/reactive/stream')`.

## 3. Build, Test & Deployment

```powershell
# Run Kafka Streams + Saga tests and WebFlux Reactive tests (JDK 21)
..\build.ps1 test -pl poc-5-fraud-engine/fraud-engine-service,poc-5-fraud-engine/fraud-reactive-stream-service -am

# Build pure React Hooks frontend (Vite)
npm --prefix frontend run build

# Helm deployments (core + reactive service)
helm upgrade --install poc5-service ..\infrastructure\helm\banking-service `
  -f ..\infrastructure\helm\banking-service\values-poc5.yaml --namespace poc-5 --create-namespace
helm upgrade --install poc5-reactive ..\infrastructure\helm\banking-service `
  -f ..\infrastructure\helm\banking-service\values-poc5-reactive.yaml --namespace poc-5 --create-namespace
```

- **Tests:**
  - [`Poc5FraudTest.java`](fraud-engine-service/src/test/java/com/banking/poc5/Poc5FraudTest.java) (`TopologyTestDriver` tumbling window + grace period + Fraud Review Saga compensation)
  - [`Poc5ReactiveFraudTest.java`](fraud-reactive-stream-service/src/test/java/com/banking/poc5/reactive/Poc5ReactiveFraudTest.java) (`StepVerifier` + `WebTestClient` JWT auth)
- **Observability:** Grafana dashboard [`poc5-fraud.json`](../infrastructure/grafana/dashboards/poc5-fraud.json).

- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

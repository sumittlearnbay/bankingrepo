# Enterprise Banking Suite — End-to-End Flows & Technology Matrix (All 6 POCs)

## 1. Platform-Wide Request, Protocol, Security, Saga & Deployment Flow

```mermaid
flowchart LR
    UI["React 19 Pure Hooks UI (:3001-:3006)<br/>Zustand 5 (6 middlewares) + Axios + SSE"] -->|OIDC / RS256 JWT| KC["Keycloak 26 (:8180)"]
    UI -->|"/api/v1/** / SSE / /graphql"| EDGE["AWS EC2 Nginx (:80) / Istio Ingress"]
    EDGE --> GW["Spring Cloud Gateway WebFlux (:8080)<br/>Redis Rate Limit + JWT Validation"]
    GW --> P1["POC 1 Account (:8081 | gRPC :9091 | /graphql | WebFlux/WebClient)"]
    GW --> P2["POC 2 Payment (:8082 | gRPC :9092 | /graphql | WebFlux/WebClient)"]
    GW --> P3["POC 3 Integration (:8083 | gRPC :9093 | /graphql | WebFlux/WebClient)"]
    GW --> P4["POC 4 Settlement (:8084 | gRPC :9094 | /graphql | WebFlux/WebClient)"]
    GW --> P5["POC 5 Fraud (:8086 | gRPC :9095 | /graphql | WebClient)"]
    GW --> P5R["POC 5 Fraud WebFlux Netty (:8088)"]
    GW --> P6["POC 6 ITSM (:8087 | gRPC :9096 | /graphql | WebFlux/WebClient)"]
    P1 & P2 & P3 & P4 & P5 & P6 --> SAGA["Shared SagaOrchestrator<br/>Idempotency + Retries + Timeouts + Compensation + Audit + DLQ"]
    P1 & P2 & P3 & P4 & P5 & P6 --> DATA["PostgreSQL 17 · Kafka KRaft 3.9 · Redis 7 (Lettuce)"]
    P1 & P2 & P3 & P4 & P5 & P5R & P6 --> OTEL["OpenTelemetry -> Tempo (Traces) + Prometheus (Metrics) -> Grafana 11 (:3000)"]
```

## 2. Summary Flow & Technology Used Across All 6 POCs

| POC | Ports (HTTP / gRPC / UI) | End-to-End Business & Multi-Protocol Flow | Key Java, Spring, gRPC, GraphQL, WebFlux & Data Tech | React 19 Hooks & UI Tech |
|---|---|---|---|---|
| **POC 1** ([FLOW_AND_TECH.md](poc-1-account-management/FLOW_AND_TECH.md)) | `:8081` / `:9091` / `:3001` | UI / GraphQL (`onboardCustomer`) / gRPC (`OnboardAccount`) -> `WebClient` KYC pre-check -> Saga (`CUSTOMER_REGISTRATION` -> Camel `direct:kycVerify` w/ `Semaphore(5)` -> `CREATE_ACCOUNT` -> `ACTIVATE_ACCOUNT` -> `PUBLISH_ACCOUNT_EVENT`) -> `Sinks.Many` SSE & GraphQL subscription | Java 21 Virtual Threads, **gRPC (`account_service.proto`)**, **GraphQL (`schema.graphqls`)**, **WebFlux & `WebClient` (`ReactiveAccountKycService`)**, Apache Camel 4.24, `ReentrantLock`, `Semaphore(5, true)`, `TransactionTemplate`, PostgreSQL 17 | `.jsx` Pure Hooks: `useActionState`, `useId`, `useImperativeHandle`, `forwardRef`, `useLayoutEffect`, `useReducer`, `useCallback`, `useRef`, `useState`, Zustand `useSagaStore` |
| **POC 2** ([FLOW_AND_TECH.md](poc-2-payment-platform/FLOW_AND_TECH.md)) | `:8082` / `:9092` / `:3002` | `WebClient` quote (`GET /reactive/quote`) -> REST / GraphQL (`executePayment`) / gRPC (`InitiatePayment`) -> Saga (`INITIATE` -> `VALIDATE` -> `RESERVE` -> `DEBIT` -> `CREDIT` -> `@Transactional UPDATE_LEDGER + PaymentOutboxEvent` -> `CONFIRM`) -> `Sinks.Many` SSE & GraphQL `paymentEvents` | Java 21 Virtual Threads, **gRPC (`payment_service.proto`)**, **GraphQL (`schema.graphqls`)**, **Spring WebFlux & `WebClient` (`Mono`, `Flux`, `Sinks.Many`, `Retry.backoff`)**, Transactional Outbox, `ReentrantLock`, PostgreSQL 17 | `.jsx` Pure Hooks: `useActionState`, `useOptimistic`, `useTransition`, `useSyncExternalStore`, `useEffectEvent`, `useCallback`, `useEffect`, `EventSource` SSE |
| **POC 3** ([FLOW_AND_TECH.md](poc-3-integration-platform/FLOW_AND_TECH.md)) | `:8083` / `:9093` / `:3003` | REST / GraphQL (`executeIntegration`) / gRPC (`DispatchPartnerMessage`) -> `IntegrationSagaService` + Camel `direct:partnerInbound` & `direct:batchPipeline` (28 EIPs) or `WebClient` `/reactive/dispatch` (`Retry.max` + DLQ fallback) -> `Sinks.Many` SSE & GraphQL `dispatchEvents` | Java 21, **gRPC (`integration_service.proto`)**, **GraphQL (`schema.graphqls`)**, **Apache Camel 4.24 (all 28 EIP DSLs)**, **Spring Integration**, **WebFlux & `WebClient`**, RS256 JWT, PostgreSQL / H2 | `.jsx` Pure Hooks: `useImperativeHandle`, `forwardRef`, `useCallback`, `useEffect`, `useRef`, `useState`, `EventSource` SSE |
| **POC 4** ([FLOW_AND_TECH.md](poc-4-settlement-platform/FLOW_AND_TECH.md)) | `:8084` / `:9094` / `:3004` | **Mode A:** Narayana JTA XA 2PC (`xa_settlement` + `xa_ledger`). **Mode B:** REST / GraphQL (`settleBatch`) / gRPC (`ExecuteSettlement`) -> `SettlementSagaService` + `SettlementOutbox` + `runFinancialReconciliation()` + `WebClient` clearing notify -> `Sinks.Many` SSE & GraphQL `settlementEvents` | Java 21, **Narayana JTA/XA (`7.3.4.Final`) 2PC**, **gRPC (`settlement_service.proto`)**, **GraphQL (`schema.graphqls`)**, **WebFlux & `WebClient` (`ReactiveSettlementNotifierService`)**, Data JPA, PostgreSQL / H2 | `.jsx` Pure Hooks: `useReducer`, `useOptimistic`, `useTransition`, `useCallback` |
| **POC 5** ([FLOW_AND_TECH.md](poc-5-fraud-engine/FLOW_AND_TECH.md)) | `:8086`, `:8088` / `:9095` / `:3005` | Stream A (`:8086`): Kafka `KStream` + `KTable` (60s Tumbling Window + 10s Grace) -> `FraudReviewSagaService` (`newVirtualThreadPerTaskExecutor` + `CountDownLatch` + `CompletableFuture`) + gRPC (`EvaluateFraud`) + GraphQL (`reviewTransaction`) + `WebClient` bridge. Stream B (`:8088`): WebFlux Netty `POST /evaluate` (`Mono.zip` + `ReactiveRedis` + `WebClient`) -> `Sinks.Many` SSE | Java 21 Virtual Threads, **Kafka Streams (`KStream`, `KTable`, `TimeWindows`)**, **gRPC (`fraud_service.proto`)**, **GraphQL (`schema.graphqls`)**, **Spring WebFlux Netty & `WebClient` (`RouterFunction`, `Mono.zip`, `Flux`, `Sinks`)**, Reactive Redis (Lettuce), `CountDownLatch`, `CompletableFuture` | `.jsx` Pure Hooks: `useDeferredValue`, `useTransition`, `useMemo`, `useEffectEvent`, `useEffect`, custom `useDebounce`, `EventSource` SSE |
| **POC 6** ([FLOW_AND_TECH.md](poc-6-itsm-automation/FLOW_AND_TECH.md)) | `:8087` / `:9096` / `:3006` | REST / GraphQL (`handleAlert`) / gRPC (`TriggerIncident`) -> `IncidentAutomationSagaService` (`DETECT -> CLASSIFY -> CREATE_INCIDENT` via Camel `direct:createServiceNowIncident` -> `ASSIGN_TEAM -> EXECUTE_RECOVERY -> VERIFY -> CLOSE`) + `WebClient` PagerDuty webhook (`Retry.backoff`) -> `Sinks.Many` SSE & GraphQL `incidentEvents` | Java 21, **gRPC (`itsm_service.proto`)**, **GraphQL (`schema.graphqls`)**, **WebFlux & `WebClient` (`ReactiveItsmNotifierService`)**, **Apache Camel 4.24 (`MemoryIdempotentRepository` + DLQ)**, Shared Saga Orchestrator + Audit Trail, RS256 JWT | `.jsx` Pure Hooks: `useSyncExternalStore`, `useLayoutEffect`, `useEffectEvent`, `useEffect`, `useRef`, `useState` |

## 3. Shared Platform, Lab & Deployment Tech Stack

- **Java/Spring Advanced Lab (`java-spring-lab/`):** Java 17 `--release 17`, Java 21 (`SequencedCollection`, record patterns, Virtual Threads), Spring Core & all 8 Spring Templates/Clients, and **Spring Proxy vs AspectJ CTW `@Transactional`**.
- **Shared Frontend Kit ([UI_AND_HOOKS.md](shared-platform/frontend/shared-kit/UI_AND_HOOKS.md) · [COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md](COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md)):** Pure React 19 Hooks (`.js`/`.jsx`, zero TypeScript) — all 6 Zustand 5 middlewares + 16 custom hooks.
- **Deployment & Observability (`infrastructure/`):** Multi-stage Docker (`Dockerfile.service`), Docker Compose (`docker-compose.yml` + `docker-compose.services.yml` with HTTP & gRPC ports `9091`–`9096`), **AWS EC2 (`infrastructure/aws-ec2/`)**, Kubernetes + Helm, Istio mTLS/Canary/Fault-Injection, OpenTelemetry, Tempo, Prometheus, Grafana.

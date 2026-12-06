# POC 3 — Enterprise Integration & Core Banking Middleware

**Ports:** Backend `:8083` HTTP · `:9093` gRPC · `/graphql` GraphQL (`integration-hub-service`) · Frontend `:3003` (`@banking/poc3-ui`)  
**API Gateway Route:** `/api/v1/integration/**`, `/api/v1/partners/**` -> `http://poc3-integration:8083`

## 1. Business Objective & Saga Workflow

Connects external banking partners (ISO/SWIFT XML & JSON feeds) to core banking using Apache Camel EIPs, Spring Integration, dead-letter queues, gRPC, GraphQL, WebFlux/`WebClient`, and a durable 6-step orchestration Saga (`POC3_PARTNER_INTEGRATION`).

### Saga Steps ([`IntegrationSagaService.java`](integration-hub-service/src/main/java/com/banking/poc3/service/IntegrationSagaService.java))
1. `RECEIVE` -> Accepts partner payload
2. `TRANSFORM` -> Dispatches via Camel `ProducerTemplate` to `direct:partnerInbound`
3. `VALIDATE` -> Rejects malformed XML payloads
4. `ROUTE` -> Resolves downstream partner route
5. `DELIVER` <-> Compensation: sets `reconcileFlag = MANUAL_RECONCILE` if `failDelivery=true` (e.g., External Bank 503)
6. `CONFIRM` -> Finalizes delivery

## 2. Key Implemented Features

- **Apache Camel 28-EIP Coverage ([`EnterpriseEipRoutes.java`](integration-hub-service/src/main/java/com/banking/poc3/camel/EnterpriseEipRoutes.java)):** Exercises all 28 Camel DSL EIPs across `direct:partnerInbound`, `direct:batchPipeline`, and `direct:pollEnrichDemo`.
- **gRPC Service ([`integration_service.proto`](integration-hub-service/src/main/proto/integration_service.proto), [`IntegrationGrpcServiceImpl.java`](integration-hub-service/src/main/java/com/banking/poc3/grpc/IntegrationGrpcServiceImpl.java)):** `DispatchPartnerMessage` and `StreamDispatches` on `:9093`.
- **GraphQL API ([`schema.graphqls`](integration-hub-service/src/main/resources/graphql/schema.graphqls), [`IntegrationGraphQlController.java`](integration-hub-service/src/main/java/com/banking/poc3/graphql/IntegrationGraphQlController.java)):** `integrationStatus` (`@QueryMapping`), `executeIntegration` (`@MutationMapping`), and `dispatchEvents` (`@SubscriptionMapping`).
- **Spring WebFlux & `WebClient` ([`ReactivePartnerWebClientService.java`](integration-hub-service/src/main/java/com/banking/poc3/reactive/ReactivePartnerWebClientService.java) & [`IntegrationController.java`](integration-hub-service/src/main/java/com/banking/poc3/api/IntegrationController.java)):** Non-blocking `WebClient` partner HTTP dispatch (`POST /api/v1/integration/reactive/dispatch`) with `Retry.max(1)` + DLQ fallback and live `GET /api/v1/integration/reactive/stream` SSE feed.
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** Pure React 19 Hooks (`.jsx`).

## 3. Build, Test & Deployment

```powershell
..\build.ps1 test -pl poc-3-integration-platform/integration-hub-service -am
npm --prefix frontend run build
```

- **Tests:** [`Poc3IntegrationTest.java`](integration-hub-service/src/test/java/com/banking/poc3/Poc3IntegrationTest.java) validates JSON transformation, wire-tap/batch EIPs, malformed XML DLQ routing, integration Saga compensation, **gRPC**, **GraphQL**, and **WebFlux/`WebClient`**.
- **Observability:** Grafana dashboard [`poc3-camel.json`](../infrastructure/grafana/dashboards/poc3-camel.json).
- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

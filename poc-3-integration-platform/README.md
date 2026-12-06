# POC 3 — Enterprise Integration & Core Banking Middleware

**Ports:** Backend `:8083` (`integration-hub-service`) · Frontend `:3003` (`@banking/poc3-ui`)  
**API Gateway Route:** `/api/v1/integration/**`, `/api/v1/partners/**` -> `http://poc3-integration:8083`

## 1. Business Objective & Saga Workflow

Connects external banking partners (ISO/SWIFT XML & JSON feeds) to core banking using Apache Camel EIPs, Spring Integration, dead-letter queues, and a durable 6-step orchestration Saga (`POC3_PARTNER_INTEGRATION`).

### Saga Steps ([`IntegrationSagaService.java`](integration-hub-service/src/main/java/com/banking/poc3/service/IntegrationSagaService.java))
1. `RECEIVE` -> Accepts partner payload
2. `TRANSFORM` -> Dispatches via Camel `ProducerTemplate` to `direct:partnerInbound`
3. `VALIDATE` -> Rejects malformed XML payloads
4. `ROUTE` -> Resolves downstream partner route
5. `DELIVER` <-> Compensation: sets `reconcileFlag = MANUAL_RECONCILE` if `failDelivery=true` (e.g., External Bank 503)
6. `CONFIRM` -> Finalizes delivery

## 2. Apache Camel 28-EIP Coverage ([`EnterpriseEipRoutes.java`](integration-hub-service/src/main/java/com/banking/poc3/camel/EnterpriseEipRoutes.java))

Exercises all 28 Camel DSL EIPs across `direct:partnerInbound`, `direct:batchPipeline`, and `direct:pollEnrichDemo`:
- **Routing & Filtering:** `from`, `choice`/`when`/`otherwise`, `filter`, `recipientList`, `routingSlip`, `dynamicRouter`, `toD`, `to`
- **Transformation & Splitting:** `split`, `aggregate` (concat `AggregationStrategy`), `marshal`/`unmarshal` (Jackson JSON), `bean`, `enrich`, `pollEnrich`
- **Reliability & Traffic Control:** `idempotentConsumer` (`MemoryIdempotentRepository`), `wireTap`, `throttle`, `validate`, `multicast().parallelProcessing()`, `onException().handled(true)`, `doTry`/`doCatch`/`doFinally`
- **Spring Integration & Observability:** `spring-boot-starter-integration` + `banking-observability` + Grafana [`poc3-camel.json`](../infrastructure/grafana/dashboards/poc3-camel.json)
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** React 19 `useImperativeHandle` + `forwardRef`, `useRef`, `useState` for interactive XML payload validation preview.

- **Spring WebFlux & `WebClient` ([`ReactivePartnerWebClientService.java`](integration-hub-service/src/main/java/com/banking/poc3/reactive/ReactivePartnerWebClientService.java) & [`IntegrationController.java`](integration-hub-service/src/main/java/com/banking/poc3/api/IntegrationController.java)):** Non-blocking `WebClient` partner HTTP dispatch (`POST /api/v1/integration/reactive/dispatch`) with `Retry.max(1)` + DLQ fallback and live `GET /api/v1/integration/reactive/stream` SSE feed.

## 3. Build, Test & Deployment

```powershell
# Run POC 3 integration & Camel EIP tests (JDK 21)
..\build.ps1 test -pl poc-3-integration-platform/integration-hub-service -am

# Build pure React Hooks frontend (Vite)
npm --prefix frontend run build

# Helm deployment
helm upgrade --install poc3-service ..\infrastructure\helm\banking-service `
  -f ..\infrastructure\helm\banking-service\values-poc3.yaml `
  --namespace poc-3 --create-namespace
```

- **Tests:** [`Poc3IntegrationTest.java`](integration-hub-service/src/test/java/com/banking/poc3/Poc3IntegrationTest.java) validates JSON transformation, wire-tap/batch EIPs, malformed XML DLQ routing, and integration Saga compensation.

- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

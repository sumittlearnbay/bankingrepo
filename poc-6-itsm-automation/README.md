# POC 6 — ITSM Automation & AIOps Platform

**Ports:** Backend `:8087` HTTP · `:9096` gRPC · `/graphql` GraphQL (`itsm-automation-service`) · Frontend `:3006` (`@banking/poc6-ui`)  
**API Gateway Route:** `/api/v1/incidents/**`, `/api/v1/aiops/**` -> `http://poc6-itsm:8087`

## 1. Business Objective & Saga Workflow

Automates incident detection, severity classification (`P1_CRITICAL` vs `P2_HIGH`), idempotent ServiceNow ticket creation, on-call team assignment, self-healing remediation, health verification, and manual escalation (`POC6_ITSM_AUTOMATION`) across REST, **gRPC**, **GraphQL**, and **WebFlux/`WebClient`**.

```mermaid
flowchart LR
    A[DETECT] --> B[CLASSIFY: P1/P2]
    B --> C[CREATE_INCIDENT via Camel ServiceNow]
    C --> D[ASSIGN_TEAM]
    D --> E[EXECUTE_RECOVERY]
    E --> F[VERIFY]
    F -->|OK| G[CLOSE]
    F -. failure .-> H[Compensate: ESCALATED_MANUAL]
```

## 2. Key Implemented Features

- **gRPC Service ([`itsm_service.proto`](itsm-automation-service/src/main/proto/itsm_service.proto), [`ItsmGrpcServiceImpl.java`](itsm-automation-service/src/main/java/com/banking/poc6/grpc/ItsmGrpcServiceImpl.java)):** `TriggerIncident` & `StreamIncidents` on `:9096`.
- **GraphQL API ([`schema.graphqls`](itsm-automation-service/src/main/resources/graphql/schema.graphqls), [`ItsmGraphQlController.java`](itsm-automation-service/src/main/java/com/banking/poc6/graphql/ItsmGraphQlController.java)):** `incidents`, `incidentById`, `handleAlert`, and `incidentEvents` subscription.
- **Spring WebFlux & `WebClient` ([`ReactiveItsmNotifierService.java`](itsm-automation-service/src/main/java/com/banking/poc6/reactive/ReactiveItsmNotifierService.java), [`ItsmController.java`](itsm-automation-service/src/main/java/com/banking/poc6/api/ItsmController.java)):** Non-blocking PagerDuty notification (`.timeout(250ms)`, `Retry.backoff`, fallback) + live `/api/v1/incidents/reactive/stream` SSE.
- **Idempotent ServiceNow Camel Route ([`ServiceNowIntegrationRoutes.java`](itsm-automation-service/src/main/java/com/banking/poc6/camel/ServiceNowIntegrationRoutes.java)):** Alert fingerprint deduplication + DLQ.
- **Frontend ([`App.jsx`](frontend/src/App.jsx)):** Pure React 19 Hooks (`.jsx`).

## 3. Build, Test & Deployment

```powershell
..\build.ps1 test -pl poc-6-itsm-automation/itsm-automation-service -am
npm --prefix frontend run build
```

- **Tests:** [`Poc6ItsmTest.java`](itsm-automation-service/src/test/java/com/banking/poc6/Poc6ItsmTest.java) verifies P1/P2 classification, deduplication, ServiceNow sysId generation, manual escalation compensation + audit trail, **gRPC**, **GraphQL**, and **WebFlux/`WebClient`**.
- **Observability:** Grafana dashboard [`poc6-itsm.json`](../infrastructure/grafana/dashboards/poc6-itsm.json).
- **Frontend Hooks & UI Guide:** [frontend/UI_AND_HOOKS.md](frontend/UI_AND_HOOKS.md) · **Detailed LLD:** [FLOW_AND_TECH.md](FLOW_AND_TECH.md)

# 130 Advanced Interview Questions – Senior Java Full Stack / Architect

> **Target Level:** 14+ Years Experience — Senior Java Full Stack / Enterprise Architect  
> **Codebase Anchor:** [`COMPLETE_LLD_FLOW_AND_TECH_ARCHITECTURE.md`](COMPLETE_LLD_FLOW_AND_TECH_ARCHITECTURE.md) | [`COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md`](COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md) | [`FLOW_AND_TECH_STACK.md`](FLOW_AND_TECH_STACK.md)  
> **Coverage:** 50 React + Spring Boot Scenarios (`Q1–Q50`) · 30 React Advanced (`Q51–Q80`) · 50 Java 17 & 21 Senior/Architect (`Q81–Q130`)

Every answer follows the 5-step Senior Architect structure: **1. Concept** · **2. Architecture** · **3. Implementation** · **4. Failure scenario** · **5. Trade-off**.

---

## Section 1 – React + Spring Boot: 50 Scenario-Based Questions

### A. Full-Stack Architecture and Integration

#### 1. You have a React banking application connected to Spring Boot microservices. How would you design authentication and authorization across the frontend, API Gateway and backend services?
1. **Concept:** Centralize authentication via OAuth2 Authorization Code + PKCE (Keycloak) emitting short-lived RS256 JWT access tokens, enforced at the edge Gateway and re-verified zero-trust at each microservice via RBAC claims.
2. **Architecture:** React UI -> Keycloak (`/realms/enterprise-banking`) -> Spring Cloud API Gateway (`oauth2ResourceServer().jwt()`) -> Downstream POCs (`poc1`–`poc6`) validating JWKS and enforcing `@PreAuthorize`.
3. **Implementation:** Use [`BankingSecurityAutoConfiguration`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java) with `@EnableMethodSecurity`, Gateway JWKS check ([`application.yml`](shared-platform/api-gateway/src/main/resources/application.yml)), and `useAuth` / `useOAuth2` + `useAxiosInterceptor` in [`shared-kit`](shared-platform/frontend/shared-kit/src/hooks.js).
4. **Failure scenario:** If internal pod traffic bypasses the Gateway or keys rotate without JWKS cache eviction, stale/unauthorized callers bypass edge rules or valid tokens fail with `401`.
5. **Trade-off:** Stateless RS256 JWT validation scales horizontally without per-hop introspection vs. opaque tokens that add Gateway latency; short 5-minute TTLs limit revocation exposure.

#### 2. A user submits a payment from React, but the browser times out while the backend successfully processes it. How would you prevent duplicate transactions when the user retries?
1. **Concept:** Combine stable client-generated idempotency keys (`idempotencyKey`) with ACID server-side persistence deduplication inside the database transaction.
2. **Architecture:** React form retains `idempotencyKey` (`crypto.randomUUID()`) per logical attempt -> Gateway -> POC 2 Payment Service checks `SagaInstance` / payment `UNIQUE` key before ledger debit.
3. **Implementation:** `idempotencyKey` + `useApi` in [`shared-kit`](shared-platform/frontend/shared-kit/src/hooks.js) caches the pending key until reset; [`PaymentController`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/api/PaymentController.java) + [`SagaOrchestrator`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java) return the existing outcome on replay.
4. **Failure scenario:** Two parallel retries race milliseconds apart before commit; without a DB `UNIQUE` constraint + conflict handler, both pass validation and double-debit.
5. **Trade-off:** DB-backed idempotency guarantees crash durability over Redis-only TTL keys (which can evict early under memory pressure) at slight write overhead.

#### 3. Your React application makes five API calls when a dashboard loads. Two APIs are slow and one fails. How would you design the backend and frontend to provide a graceful user experience?
1. **Concept:** Isolate per-widget failures using independent React fetch hooks / `Promise.allSettled` paired with WebFlux `Mono.zip` + `.onErrorResume()` and Resilience4j Circuit Breakers on the backend.
2. **Architecture:** React renders skeleton cards independently -> Gateway `CircuitBreaker` filters (`poc1GatewayCb`–`poc6GatewayCb`) isolate failing upstream routes -> Backend aggregates non-critical panels with degraded placeholders.
3. **Implementation:** [`BankingCircuitBreakerService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/resilience/BankingCircuitBreakerService.java) + [`ReactiveOperatorsSupport`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java) (`Mono.zip`) run panels concurrently with per-branch fallback; UI shows per-card retry banners.
4. **Failure scenario:** Missing timeouts hold servlet/event threads waiting 30s on one failing service, exhausting connection pools and degrading healthy widgets too.
5. **Trade-off:** Partial degraded UI preserves 80%+ functionality vs. strict all-or-nothing BFF failure, requiring explicit stale/degraded visual indicators.

#### 4. A React application receives HTTP 401 after an access token expires. Explain how you would implement access-token renewal without causing multiple simultaneous refresh requests.
1. **Concept:** Use a single-flight refresh mutex (`refreshPromise` singleton) inside the shared HTTP client so N concurrent `401` calls await one refresh request and replay cleanly with the new token.
2. **Architecture:** `apiClient` intercepts `401` -> acquires `inFlightRefresh` promise -> refreshes token once at Keycloak/BFF -> notifies queued callers to replay -> updates `AuthContext` or redirects on refresh expiry.
3. **Implementation:** Implemented via `refreshAccessTokenSingleFlight(refreshFn)` + 401 response interceptor in [`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js), clearing `inFlightRefreshPromise = null` in `.finally()`.
4. **Failure scenario:** Without single-flight locking, 5 concurrent dashboard calls receiving `401` send 5 parallel refresh calls; with refresh-token rotation enabled, calls #2–#5 trigger reuse detection and revoke the user's entire session.
5. **Trade-off:** In-memory mutex resolves single-tab bursts effortlessly vs. `navigator.locks` Web Locks API required if multi-tab coordination is also needed.

#### 5. Your Spring Boot API returns 10,000 customer records. React takes several seconds to render the page. How would you optimize the complete request-response flow?
1. **Concept:** Eliminate full-table transfers via server-side keyset/pageable queries, lightweight Java `record` projections, Elasticsearch full-text search, gzip/HTTP2, and UI row virtualization.
2. **Architecture:** React virtual table -> Gateway -> Spring Data `Pageable` / keyset SQL or `BankingElasticSearchService` -> returns 25–50 visible rows -> React virtualizer mounts only visible DOM nodes.
3. **Implementation:** Use `Pageable` endpoints (`GET /api/v1/onboarding/accounts/page` in [`AccountController`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java), `/api/v1/payments/page` in [`PaymentController`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/api/PaymentController.java)) + [`BankingElasticSearchService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java) instead of loading 10k entities into heap/DOM.
4. **Failure scenario:** Serializing 10,000 JPA entities triggers N+1 lazy queries, excessive Jackson allocation/GC spikes, and browser main-thread layout thrashing.
5. **Trade-off:** Server-side cursor pagination + ES index scales cleanly to millions of rows vs. client-side filtering/sorting, trading arbitrary jump-to-page-500 ergonomics.

#### 6. A customer updates their profile in React, but another user has already modified the same record. How would you implement optimistic locking using Spring Boot and JPA?
1. **Concept:** Track row concurrency via JPA `@Version` mapped to HTTP `ETag` / `If-Match` (or DTO `version` field), failing concurrent stale overwrites with `409 Conflict` / `412`.
2. **Architecture:** GET sends `version` -> React keeps `version` in form state -> PUT submits `version` -> Hibernate executes `UPDATE ... WHERE id=? AND version=?` -> 0 modified rows throws `ObjectOptimisticLockingFailureException`.
3. **Implementation:** `@Version` is on mutable entities across all 6 POCs (e.g., `BankAccountEntity` in [`AccountDomain`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/domain/AccountDomain.java), `WalletAccount` in [`PaymentDomain`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/domain/PaymentDomain.java)); `PUT /accounts/{id}/versioned` + [`BankingGlobalExceptionAutoConfiguration`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java) returns HTTP `409 Conflict` with `traceId`.
4. **Failure scenario:** Fetching fresh entity from DB inside PUT and blindly copying fields without setting the client's `version` defeats `@Version` checking completely (silent last-write-wins overwrite).
5. **Trade-off:** Optimistic locking avoids holding long DB locks across human think-time vs. pessimistic `SELECT FOR UPDATE`, requiring UI conflict-merge UX.

#### 7. Your React application displays stale account balances after a payment. How would you implement cache invalidation and UI synchronization?
1. **Concept:** Pair transactional post-commit cache invalidation (`AFTER_COMMIT` Redis eviction) with server-pushed WebFlux SSE events and client query invalidation.
2. **Architecture:** Payment commits in POC 2 -> publishes Kafka/internal event after commit -> evicts Redis balance cache & pushes SSE frame via `Sinks.Many` -> React `EventSource` + `useKafkaEvents` triggers immediate store/query refresh.
3. **Implementation:** Combine `Sinks.Many` in [`ReactiveAccountKycService`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/reactive/ReactiveAccountKycService.java) / [`ReactivePaymentClientAndStreamService`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/reactive/ReactivePaymentClientAndStreamService.java) with `EventSource` + `useKafkaEvents` in [`shared-kit`](shared-platform/frontend/shared-kit/src/hooks.js).
4. **Failure scenario:** Evicting Redis *before* DB commit lets a concurrent reader cache the old balance before commit finishes, serving stale data until TTL expires.
5. **Trade-off:** `AFTER_COMMIT` invalidation + SSE push achieves sub-second multi-tab freshness vs. lazy TTL polling, adding minor SSE connection management.

#### 8. A user clicks Submit multiple times, creating duplicate records. How would you solve this at both React and Spring Boot levels?
1. **Concept:** Apply synchronous frontend submit-locking (`useRef` mutex + disabled button) backed by mandatory server-side `idempotencyKey` + DB `UNIQUE` constraint.
2. **Architecture:** React `idempotencyKey` + `useApi` blocks rapid double clicks synchronously -> POC controller forwards `idempotencyKey` -> `SagaOrchestrator` deduplicates inside Postgres ACID transaction.
3. **Implementation:** Use `useRef` + stable `idempotencyKey` in [`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js) and [`SagaOrchestrator`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java) on `saga_instance(idempotency_key)`.
4. **Failure scenario:** Using only React `useState(isSubmitting)` leaves an async batching gap on rapid double clicks; relying only on UI leaves `curl`/proxy retries unprotected.
5. **Trade-off:** Layered client + server deduplication prevents accidental UX clicks *and* network/replay duplicates with minimal added storage.

#### 9. Your backend has three independent services: Customer, Account and Transaction. How would you design a React dashboard that aggregates information without creating excessive frontend API calls?
1. **Concept:** Use a reactive **BFF / Gateway Aggregation** endpoint calling downstream services concurrently via `Mono.zip` over low-latency gRPC/HTTP2 (or GraphQL endpoint) returning one tailored response.
2. **Architecture:** React makes 1 request -> BFF dispatches parallel non-blocking `WebClient` / gRPC calls to Customer, Account (`poc-1`), Transaction (`poc-2`) -> aggregates with per-service fallback -> returns single JSON payload.
3. **Implementation:** [`ReactiveOperatorsSupport`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java) demonstrates `Mono.zip` aggregation, complemented by GraphQL schemas (`schema.graphqls`) in all 6 POCs.
4. **Failure scenario:** Using raw `Mono.zip` without `.onErrorResume()` causes an outage in Transaction history to fail Customer and Account display entirely.
5. **Trade-off:** BFF/GraphQL reduces WAN chatter and browser connection limits vs. client-side fan-out, introducing a single aggregator hop needing isolated circuit breakers.

#### 10. How would you implement role-based UI rendering in React while ensuring that Spring Security independently enforces authorization?
1. **Concept:** Derive React visibility (`<RoleGate>`, route guards) from decoded JWT claims strictly as UX convenience, while enforcing authoritative method/URL RBAC in Spring Security on every request.
2. **Architecture:** Keycloak JWT carries `realm_access.roles` -> React renders menu/buttons conditionally -> Gateway validates JWT -> Downstream POC enforces `@PreAuthorize` + resource ownership check.
3. **Implementation:** Enable `@EnableMethodSecurity` in [`BankingSecurityAutoConfiguration`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java) and annotate controllers (e.g., `@PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")` in [`AccountController`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java)).
4. **Failure scenario:** Hiding an "Approve Settlement" button in React while omitting `@PreAuthorize("hasRole('ADMIN')")` lets any authenticated customer execute settlements via `curl`.
5. **Trade-off:** Placing `@PreAuthorize` on **Service methods** protects REST, GraphQL, and gRPC uniformly with zero UI trust assumptions.

#### 11. A React frontend sends a request with an incorrect JSON structure. How would you handle validation, error responses and field-level error messages using Spring Boot?
1. **Concept:** Validate immutable Java `record` request DTOs with Jakarta Bean Validation (`@Valid`) and translate binding/Jackson parse exceptions in `@RestControllerAdvice` into RFC 9457 `ProblemDetail` + `fieldErrors`.
2. **Architecture:** React Form -> Spring MVC binds JSON -> `MethodArgumentNotValidException` or `HttpMessageNotReadableException` -> Global advice maps field paths -> React binds errors beside form inputs.
3. **Implementation:** [`AccountController.OnboardRequest`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java) enforces `@NotBlank`, `@Email`, `@PositiveOrZero`; [`BankingGlobalExceptionAutoConfiguration`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java) emits RFC 9457 `ProblemDetail` (`fieldErrors`, `malformed-json`, `traceId`).
4. **Failure scenario:** Malformed enum values or bad types fail during Jackson parsing (`HttpMessageNotReadableException`) *before* `@Valid`, returning `500` or internal class names if unmapped.
5. **Trade-off:** Structured `ProblemDetail` decouples UI validation rendering from raw Java validation messages, easing localization.

#### 12. Your backend returns HTTP 500, but the frontend displays only a generic error. How would you implement centralized exception handling and meaningful error reporting?
1. **Concept:** Centralize error serialization in `@RestControllerAdvice` emitting sanitized domain error codes, safe user messages, and OpenTelemetry `traceId` while logging full stacks internally.
2. **Architecture:** Service exception -> `@RestControllerAdvice` inspects domain hierarchy & Micrometer `Tracer.currentSpan().context().traceId()` -> logs stack -> emits `{ code, message, traceId }` -> React renders actionable alert + copyable `traceId`.
3. **Implementation:** Implemented in [`BankingGlobalExceptionAutoConfiguration`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java) injecting Micrometer `Tracer` to stamp `traceId` on every `ProblemDetail` response cleanly.
4. **Failure scenario:** Returning `ex.getMessage()` verbatim leaks SQL schema constraints (`PSQLException`) or file paths to attackers.
5. **Trade-off:** Sanitizing `5xx` details behind `traceId` protects security compliance while giving SREs instant trace lookup in Grafana Tempo.

#### 13. Your React application needs real-time payment status updates. Would you choose polling, Server-Sent Events or WebSockets? Explain your architecture decision.
1. **Concept:** Prefer **Server-Sent Events (SSE)** for unidirectional server-to-browser real-time updates (payment status, fraud alerts), **WebSockets** only for bidirectional high-frequency duplex protocols, and **polling** as a degraded fallback.
2. **Architecture:** WebFlux controller exposes `Flux<ServerSentEvent<T>>` backed by `Sinks.Many` (`text/event-stream`) -> React `EventSource` (`EventSource` + `useKafkaEvents`) receives push events with native auto-reconnect.
3. **Implementation:** Built across all 6 POCs (e.g., [`ReactivePaymentClientAndStreamService`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/reactive/ReactivePaymentClientAndStreamService.java) + `EventSource` + `useKafkaEvents` in [`shared-kit`](shared-platform/frontend/shared-kit/src/hooks.js)).
4. **Failure scenario:** Proxies/ALBs drop idle SSE HTTP connections after 60s without server heartbeat frames, or blocking MVC controllers pin servlet threads indefinitely.
5. **Trade-off:** SSE rides standard HTTP/2 with zero custom framing/sticky WS issues vs. WebSockets' full-duplex complexity when client->server messages already use REST.

#### 14. A React component triggers the same API request multiple times during rendering. How would you investigate and fix the problem?
1. **Concept:** Identify whether duplicate calls originate from React `<StrictMode>` dev double-effects, unstable reference dependencies (`{}` or `() => ...`) in `useEffect`, or missing `AbortController` cleanup.
2. **Architecture:** Inspect Network initiator + React DevTools Profiler -> stabilize callback/query dependencies -> clean up in-flight requests via `AbortController` on unmount/re-run.
3. **Implementation:** Implemented inside `useApi(url)` in [`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js) using `AbortController` cancellation on re-fetch/unmount and `axios.isCancel` filtering.
4. **Failure scenario:** Putting `setData` object or non-memoized `options` inside `useEffect` deps creates an infinite request loop hammering backend APIs.
5. **Trade-off:** Explicit primitive dependency keys + `AbortController` fix leaks and StrictMode double-fetches cleanly without removing StrictMode safety checks.

#### 15. Your Spring Boot API is slow because of an N+1 query problem. How would you identify it and optimize the database interaction?
1. **Concept:** N+1 arises when 1 parent SELECT triggers N child SELECTs during lazy serialization; inspect via Hibernate statistics / Tempo JDBC spans and fix via `@EntityGraph`, `JOIN FETCH`, `@BatchSize`, or DTO projections.
2. **Architecture:** Enable SQL count logging / OTel DataSource instrumentation -> spot N identical `SELECT * FROM child WHERE parent_id=?` -> refactor query to batch/join or read-only projection.
3. **Implementation:** Use `@EntityGraph` / two-query keyset + `WHERE id IN :ids`, set `spring.jpa.open-in-view=false`, and tune `hibernate.default_batch_fetch_size=50`.
4. **Failure scenario:** Combining collection `JOIN FETCH` with `Pageable` forces Hibernate to paginate in JVM heap (`HHH90003004`), risking OOM on large tables.
5. **Trade-off:** DTO projections / two-query batching keep memory bounded and preserve SQL `LIMIT/OFFSET` vs. eager entity graphs.

#### 16. You need to upload large KYC documents from React to Spring Boot. How would you implement secure multipart upload, size validation and storage?
1. **Concept:** Offload binary bytes using **short-lived S3 pre-signed PUT URLs** (preferred) or stream `multipart/form-data` directly to object storage while validating magic bytes, size caps, and AV status.
2. **Architecture:** React asks backend for pre-signed S3 URL -> uploads encrypted file directly to S3 with progress -> confirms upload -> Spring Boot records metadata & triggers async Kafka malware/OCR scan.
3. **Implementation:** Implemented `POST /api/v1/onboarding/kyc-documents` in [`AccountController`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java) verifying size (`<= 5MB`) + PDF/PNG/JPEG magic bytes (`detectSafeMagicType`) and returning a UUID receipt + `413` handling in [`BankingGlobalExceptionAutoConfiguration`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java).
4. **Failure scenario:** Calling `file.getBytes()` buffers huge PDFs inside heap causing `OutOfMemoryError`, or trusting client `Content-Type` lets attackers upload executable HTML/scripts.
5. **Trade-off:** Pre-signed object-store uploads save Spring Boot RAM/threads completely vs. gateway-proxied streaming required for strict synchronous DLP inspection.

#### 17. How would you implement pagination, sorting and filtering across React, Spring Boot and PostgreSQL for millions of transactions?
1. **Concept:** Replace slow `OFFSET` SQL scans with **keyset (cursor) pagination** on indexed `(created_at, id)` columns and offload free-text filtering to **Elasticsearch** (`multi_match`).
2. **Architecture:** React table passes `?cursor=...&size=50&q=...` -> Postgres seeks directly via composite index `(account_id, created_at DESC, id DESC)` or queries [`BankingElasticSearchService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java) -> returns items + `nextCursor`.
3. **Implementation:** Whitelist sortable field names in backend enum (never concatenate raw `?sort=` into native SQL) and index searchable banking records into per-POC Elasticsearch indices (`poc1-accounts`–`poc6-incidents`).
4. **Failure scenario:** Unbounded `LIKE '%query%'` forces sequential scans over millions of rows, saturating DB IOPS and stalling concurrent payments.
5. **Trade-off:** Keyset pagination + ES search achieves flat sub-50ms latency at 100M rows vs. `Page<T>` count queries, giving up arbitrary page-number jumps.

#### 18. A React application uses multiple backend APIs, but one downstream service is unavailable. How would you prevent the entire dashboard from failing?
1. **Concept:** Isolate every panel using React `<ErrorBoundary>` + independent async hooks alongside Gateway/Service **Resilience4j Circuit Breakers** and fast fallback payloads.
2. **Architecture:** Gateway routes (`poc1GatewayCb`–`poc6GatewayCb`) trip after 50% error rate -> forward fast (`503`) to [`GatewayFallbackController`](shared-platform/api-gateway/src/main/java/com/banking/platform/gateway/BankingGatewayApplication.java) -> React degrades only that panel.
3. **Implementation:** Service tier wraps external `WebClient` & Elasticsearch calls in [`BankingCircuitBreakerService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/resilience/BankingCircuitBreakerService.java) returning local mirror / degraded defaults instead of throwing.
4. **Failure scenario:** Leaving HTTP timeouts infinite stalls all browser connections and backend worker pools until healthy microservices also fail.
5. **Trade-off:** Fast-fail degraded UI maximizes uptime for unrelated banking flows vs. strict consistent failures, requiring clear degraded status indicators.

#### 19. You need to implement a multi-step customer registration process involving KYC, account creation and activation. How would you coordinate the frontend workflow and backend Saga?
1. **Concept:** Coordinate client multi-step wizard state (`useReducer` + backend `sagaId`) with a persistent orchestrated **Saga** supporting automated reverse **compensations**.
2. **Architecture:** React submits step/workflow -> POC 1 [`OnboardingSagaService`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/service/OnboardingSagaService.java) runs `SagaOrchestrator`: Reserve Profile -> KYC Verification -> Create Account -> Compensate on failure.
3. **Implementation:** [`SagaOrchestrator`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java) checkpoints every step in Postgres (`saga_instance`, `saga_step_log`) while React renders live step states.
4. **Failure scenario:** Downstream KYC rejects after customer row creation and compensation hits a transient DB blip; without idempotent compensations & persisted Saga log, orphaned records persist.
5. **Trade-off:** Orchestrated Saga gives clear centralized step visibility for React wizards vs. Choreography, making end-to-end flow easy to audit and debug.

#### 20. How would you implement API versioning so that an older React application continues working while the Spring Boot backend evolves?
1. **Concept:** Default to backward-compatible additive JSON evolution; use explicit URI versioning (`/api/v1/`, `/api/v2/`) with RFC 8594 `Deprecation`/`Sunset` headers when breaking contracts are unavoidable.
2. **Architecture:** Stale cached React v1 bundles hit `/api/v1/**` via Gateway -> backend v1 controller adapter maps to new core domain service -> v2 React uses `/api/v2/**`.
3. **Implementation:** Route versioned paths in [`api-gateway/application.yml`](shared-platform/api-gateway/src/main/resources/application.yml), ignore unknown JSON properties, and use `@deprecated` directives in POC GraphQL schemas rather than deleting fields.
4. **Failure scenario:** Renaming an existing JSON key in-place crashes older cached SPA bundles immediately on deploy.
5. **Trade-off:** URI path adapters isolate clients cleanly with slightly higher controller maintenance during overlap windows.

---

### C. Security and Authentication

#### 21. Your application uses JWT authentication. Where should access tokens be stored, and what are the security trade-offs between cookies and browser storage?
1. **Concept:** Avoid `localStorage`/`sessionStorage` for persistent tokens (trivial XSS theft); store tokens either inside an **`HttpOnly; Secure; SameSite=Lax/Strict` BFF cookie** or keep short-lived access tokens strictly in **JS memory**.
2. **Architecture:** Browser -> BFF Gateway holds refresh token in `HttpOnly` cookie (or issues memory-only short JWT + `HttpOnly` refresh cookie scoped to `/oauth/refresh`).
3. **Implementation:** Keep access tokens in closure/React memory inside `AuthProvider` (`shared-kit`), zero `localStorage` persistence of secrets, pair cookies with CSRF protection.
4. **Failure scenario:** Any XSS injection (`eval`, rogue dependency) reads `localStorage.getItem('jwt')` and exfiltrates full account control off-domain.
5. **Trade-off:** `HttpOnly` cookies defeat XSS token exfiltration at the cost of handling CSRF (`SameSite` + XSRF header), while memory-only JWT requires silent refresh on tab reload.

#### 22. A malicious website attempts to invoke your Spring Boot APIs using an authenticated user's browser session. How would you defend against CSRF?
1. **Concept:** Enforce **`SameSite=Lax/Strict` cookies**, **`CookieCsrfTokenRepository` / `SpaCsrfTokenRequestHandler`**, and strict CORS origin checks whenever cookie authentication is used.
2. **Architecture:** Cross-site form POST attaches cookie (if permissive) but cannot read `XSRF-TOKEN` cookie due to Same-Origin Policy -> Spring `CsrfFilter` rejects requests missing matching `X-XSRF-TOKEN` header (`403`).
3. **Implementation:** Configure `SpaCsrfTokenRequestHandler` in Spring Security for cookie flows; when strictly using `Authorization: Bearer` headers (never cookies), browsers don't auto-attach credentials so CSRF surface is eliminated.
4. **Failure scenario:** Combining cookie auth with `.csrf(csrf -> csrf.disable())` lets any malicious page trigger hidden POST transfers.
5. **Trade-off:** `SameSite=Lax` + Double-Submit CSRF token adds minimal header wiring while completely blocking forged cross-origin mutations.

#### 23. Your React application uses Google OAuth2 login with Spring Security. Explain the complete authorization-code flow, including redirect URI validation and token handling.
1. **Concept:** Use **Authorization Code + PKCE** (`oauth2Login()` BFF or SPA PKCE), exchanging a short-lived single-use `code` server-side for Google tokens and verifying OIDC `id_token` `iss`, `aud`, signature, `state`, and `nonce`.
2. **Architecture:** React -> Spring/Keycloak `/oauth2/authorization/google` -> Google Consent -> exact `redirect_uri` callback with `code` + `state` -> backend validates `state`, posts `code` + `client_secret` + `code_verifier` -> issues bank session/JWT.
3. **Implementation:** Register Google IdP in Keycloak ([`enterprise-banking-realm.json`](infrastructure/keycloak/enterprise-banking-realm.json)) with exact HTTPS redirect URIs (zero wildcards) and verify `email_verified=true`.
4. **Failure scenario:** Wildcard redirect URI + open redirect leaks the authorization `code`; missing `state` permits login CSRF tying victim browser to attacker's Google account.
5. **Trade-off:** BFF `oauth2Login()` keeps `client_secret` and upstream OAuth tokens totally off the browser vs. pure public-client SPA PKCE.

#### 24. A user manually changes a customer ID in the browser URL and accesses another customer's account. How would you prevent IDOR vulnerabilities?
1. **Concept:** Never trust URL/body IDs as proof of ownership; extract identity exclusively from verified `Jwt.getSubject()` and enforce **owner/tenant predicates** in both `@PreAuthorize` and SQL queries.
2. **Architecture:** `GET /accounts/{id}` -> Service verifies `account.ownerId.equals(jwt.sub)` or `hasRole('ADMIN')` -> rejects unauthorized access (`403`/`404`), using opaque UUIDs instead of sequential numbers.
3. **Implementation:** Enforce `@PreAuthorize("hasRole('ADMIN') or @accountAuthz.isOwner(#id, authentication)")` and scoped repository queries (`findByIdAndCustomerId`) across POC 1–6.
4. **Failure scenario:** Checking only `@PreAuthorize("isAuthenticated()")` lets any logged-in user iterate `/accounts/1001..9999` and read all customer balances.
5. **Trade-off:** Scoped SQL + service `@PreAuthorize` checks block horizontal privilege escalation across REST, GraphQL, and gRPC at negligible cost.

#### 25. Your React frontend hides administrative buttons from normal users. Is this sufficient authorization? Explain the backend controls required.
1. **Concept:** **No.** Frontend checks are trivial to bypass in browser DevTools or cURL; authorization must be enforced on **every backend transport and endpoint**.
2. **Architecture:** Default-deny Spring Security filter chain -> Gateway route policies -> Service-layer `@PreAuthorize` -> Database row-level ownership filtering -> Security Audit logs.
3. **Implementation:** [`BankingSecurityAutoConfiguration`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java) denies unauthenticated requests and records `ACCESS_DENIED` events via audit logger (`JwtSecurityTest`), backed by `@PreAuthorize` on controllers/services.
4. **Failure scenario:** Securing a REST endpoint while leaving the matching GraphQL mutation or gRPC handler unannotated leaves an open backdoor.
5. **Trade-off:** Enforcing RBAC at the **Service layer** covers REST, GraphQL, and gRPC uniformly with zero UI trust.


#### 26. How would you implement refresh-token rotation and revoke compromised sessions?
1. **Concept:** Mint single-use opaque refresh tokens tied to a `familyId` stored as SHA-256 hashes in Redis/DB; every refresh rotates to a new token and marks the old spent, immediately revoking the whole family on reuse detection.
2. **Architecture:** React sends refresh cookie -> Keycloak/Auth Service checks Redis family state -> rotates `old -> used, new -> active` -> replay of used token revokes entire session family and flags active `jti` on Gateway deny-list.
3. **Implementation:** Configure Keycloak refresh revocation (`revokeRefreshToken: true`, `refreshTokenMaxReuse: 0`), backed by Redis key expiry and optional Gateway `jti` blocklist filter for immediate P1 lockout.
4. **Failure scenario:** Two parallel tabs send the same refresh token concurrently, accidentally triggering reuse detection unless guarded by browser `Web Locks` single-flight mutex or a brief 5s rotation grace period.
5. **Trade-off:** Refresh rotation + short 5-min access TTL contains stolen tokens rapidly without adding DB lookups to every normal REST/gRPC call.

#### 27. Your Spring Boot APIs are protected by JWT, but one microservice needs to call another microservice. Would you propagate the original token or use service credentials? Explain the trade-offs.
1. **Concept:** Propagate the caller's **user JWT** (or RFC 8693 Token Exchange) for synchronous user-driven calls requiring downstream audit/RBAC (`POC 2 -> POC 1`), and use **OAuth2 `client_credentials` + mTLS** for async Kafka/scheduled jobs without a human user.
2. **Architecture:** Request -> Service A attaches `Authorization: Bearer <jwt>` via `WebClient` `ExchangeFilterFunction` / gRPC `Metadata` -> Service B authorizes both end-user `sub` and caller mTLS SAN/client `azp`.
3. **Implementation:** Propagate bearer tokens explicitly via Reactor `Context` (`Mono.deferContextual`) inside WebFlux `WebClient` calls rather than `SecurityContextHolder` ThreadLocal, plus `OAuth2AuthorizedClientManager` for background service tokens.
4. **Failure scenario:** Reading `SecurityContextHolder` inside reactive Netty callbacks returns `null` or leaks an earlier thread user's identity if improperly cleared across pools.
5. **Trade-off:** User JWT propagation preserves end-to-end auditability & least privilege vs. `client_credentials` simplicity; Token Exchange adds IdP complexity in exchange for actor delegation claims (`act`).

#### 28. How would you prevent XSS attacks when React renders user-generated HTML received from Spring Boot?
1. **Concept:** Rely on React JSX auto-escaping for plain text; when rich HTML is required, sanitize both server-side and client-side (`DOMPurify`), enforce strict `Content-Security-Policy`, and reject `javascript:` URIs.
2. **Architecture:** Input -> Spring Boot OWASP HTML Sanitizer strips scripts/handlers -> Output -> React runs `DOMPurify.sanitize(html)` -> Gateway emits strict `Content-Security-Policy: script-src 'self'`.
3. **Implementation:** Zero raw `dangerouslySetInnerHTML` in [`shared-kit`](shared-platform/frontend/shared-kit/src/BankingShell.jsx); `sanitizeSafeUrl()` in [`hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js) enforces `https:`/`http:` scheme validation.
4. **Failure scenario:** Blacklist regex `<script>` checks allow `<img src=x onerror=...>` or `<a href="javascript:...">` payloads to execute stolen-session scripts.
5. **Trade-off:** Rendering structured Markdown/JSON AST avoids HTML parser bypasses altogether compared to sanitized raw HTML.

#### 29. Your application has multiple React routes and different permission levels. How would you design route protection and backend method-level security?
1. **Concept:** Map capability permissions (`PAYMENT_APPROVE`, `INCIDENT_TRIAGE`) consistently across a lazy React route manifest (`<ProtectedRoute>`) and backend service `@PreAuthorize` annotations.
2. **Architecture:** Central `ROUTE_CONFIG` guards lazy React chunks -> Gateway validates OAuth2 scopes -> Service-layer `MethodSecurity` checks fine-grained permissions before touching persistence.
3. **Implementation:** Use `@EnableMethodSecurity` from [`BankingSecurityAutoConfiguration`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java), annotate controllers/services (`hasAnyRole`), and wrap React `React.lazy` routes in permission gates.
4. **Failure scenario:** Relying on client route filtering without backend `@PreAuthorize` or forgetting method security on sibling GraphQL/gRPC entry points exposes admin mutations directly.
5. **Trade-off:** Service-layer `@PreAuthorize` protects REST, GraphQL, and gRPC uniformly while keeping client permission gates aligned cleanly.

#### 30. How would you protect a payment API against replay attacks, request tampering and duplicate submissions?
1. **Concept:** Combine **mTLS + HMAC/JWS request signatures + timestamped nonces** (anti-tampering/replay) with **database-enforced `idempotencyKey` + `payloadSha256`** matching (anti-duplicate).
2. **Architecture:** Client sends `X-Idempotency-Key`, `X-Timestamp`, `X-Nonce`, HMAC signature -> Gateway checks 5-min skew & Redis `SETNX` nonce -> Service stores `(idempotencyKey, payloadSha256)` in Postgres.
3. **Implementation:** [`SagaOrchestrator`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java) tracks unique `idempotencyKey` on [`SagaInstance`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaModels.java); mismatching payload hashes under the same key return `422`.
4. **Failure scenario:** Reusing an old `idempotencyKey` with mutated `amount` or `recipient` returns cached wrong receipt or triggers unauthorized transfer if hash comparison is skipped.
5. **Trade-off:** Redis nonce window + Postgres idempotency hash adds <3ms overhead while defeating replay, tampering, and retry duplicates simultaneously.

---

### D. Performance, Concurrency and Reactive Integration

#### 31. A React page sends requests for every keystroke in a customer search field. How would you implement debouncing, cancellation and backend optimization?
1. **Concept:** Combine **300ms input debouncing**, **`AbortController` cancellation** of superseded HTTP calls, and **Elasticsearch full-text `multi_match` queries** protected by Resilience4j Circuit Breaker.
2. **Architecture:** Keystroke -> `useDebouncedValue(term, 300)` -> `AbortController` cancels prior request -> `GET /search?q=...` -> [`BankingElasticSearchService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java) runs ES DSL query (or fallback local mirror) -> renders latest results only.
3. **Implementation:** `useDebounce` + `AbortController` on React; `/search` endpoints in all 6 POCs delegating to `BankingElasticSearchService` across `poc1-accounts`–`poc6-incidents`.
4. **Failure scenario:** Out-of-order HTTP responses allow an older slower search (`"jo"`) arriving after `"john"` to overwrite newer UI rows if abort/sequence validation is omitted.
5. **Trade-off:** 300ms debounce + ES cuts DB load >90% at trivial perceptual keystroke latency cost.

#### 32. Your Spring Boot application uses WebFlux, but database operations use Spring Data JPA. Does this make the application fully reactive? What would you change?
1. **Concept:** **No.** JDBC/Hibernate blocks calling OS threads on socket I/O, starving Netty's fixed event-loop threads; switch either to **R2DBC** or wrap JPA explicitly on **`Schedulers.boundedElastic()`** (`JpaFluxRepository`).
2. **Architecture:** Pure non-blocking tier (`poc5-fraud-reactive-stream` using Netty + Reactive Redis) vs. JPA tier (`poc1`–`poc6`) wrapping blocking repos via bounded scheduler offloading.
3. **Implementation:** [`JpaFluxRepository`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/JpaFluxRepository.java) executes blocking `JpaRepository` calls inside `Mono.fromCallable(...).subscribeOn(Schedulers.boundedElastic())`, while [`ReactiveFraudScoringService`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/service/ReactiveFraudScoringService.java) runs lock-free reactive Redis + WebClient.
4. **Failure scenario:** Placing `@Query Mono<T>` directly in a `JpaRepository` fails startup (`Reactive Repositories are not supported by JPA`), or calling JPA on `Schedulers.parallel()` locks up Netty/Reactor workers.
5. **Trade-off:** `R2DBC` delivers highest raw thread efficiency, whereas `JpaFluxRepository` retains Hibernate/JTA XA semantics while isolating Netty event loops.

#### 33. Your React application needs to display live transaction events from a Spring Boot service using Flux. Explain the implementation using Sinks.Many and SSE.
1. **Concept:** Publish live events into a hot multicast **`Sinks.Many<T>`** exposed over `text/event-stream` (`Flux<ServerSentEvent<T>>`), consumed cleanly via React `EventSource` (`EventSource` + `useKafkaEvents`).
2. **Architecture:** Domain service emits event -> `Sinks.many().multicast().onBackpressureBuffer(256, false)` pushes down `Flux` with keepalive ticks -> React hook parses JSON frames into capped live UI feed.
3. **Implementation:** Wired in all 6 POCs (e.g. [`ReactiveAccountKycService`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/reactive/ReactiveAccountKycService.java), [`ReactivePaymentClientAndStreamService`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/reactive/ReactivePaymentClientAndStreamService.java)) + `EventSource` + `useKafkaEvents` in [`shared-kit`](shared-platform/frontend/shared-kit/src/hooks.js).
4. **Failure scenario:** `Sinks.many().multicast().unbounded()` leaks JVM heap if stalled browsers stop reading, while `directBestEffort()` drops bursty events silently.
5. **Trade-off:** Bounded `Sinks.Many` SSE avoids WebSocket statefulness and scales cleanly over HTTP/2, requiring Redis PubSub/Kafka fan-out when running multiple backend replicas.

#### 34. A WebClient call to a fraud detection service takes 8 seconds. How would you implement timeout, retry, fallback and circuit-breaking behaviour?
1. **Concept:** Stack **Resilience4j `CircuitBreaker`**, strict per-attempt **`.timeout()`**, bounded jittered **`.retryWhen()`** (idempotent/safe calls only), and deterministic **`.onErrorResume()` fallback**.
2. **Architecture:** `WebClient` request -> `timeout(2s)` -> `retryWhen(Retry.backoff(2, 100ms))` -> wrapped by `CircuitBreakerOperator.of(cb)` -> opens after failure threshold -> instant fallback `REVIEW` decision.
3. **Implementation:** [`BankingCircuitBreakerService.executeProtected`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/resilience/BankingCircuitBreakerService.java) wraps POC `WebClient` & Elasticsearch calls (`poc2-fraud-precheck-cb`, `poc5-reactive-sanction-cb`).
4. **Failure scenario:** Retrying *outside* CircuitBreaker multiplies load 3x against a struggling service; waiting 8s per call triggers upstream Gateway cascading timeouts.
5. **Trade-off:** Fast 2s SLA cutoff + degraded `REVIEW` state protects payment availability at the cost of deferred async fraud scoring for edge spikes.

#### 35. Your Spring Boot application experiences thread exhaustion during peak traffic. How would you investigate whether the issue is caused by blocking I/O, database connections or thread-pool configuration?
1. **Concept:** Correlate live **thread dumps (`jcmd Thread.print`)**, **HikariCP metrics (`hikaricp.connections.pending/active`)**, **Tomcat/Virtual-Thread pin traces**, and **OpenTelemetry Tempo spans** to isolate exact wait points.
2. **Architecture:** Check Prometheus -> capture thread dump & JFR -> inspect dominant blocked stack (`HikariPool.getConnection` vs `SocketInputStream.read` vs lock monitor `synchronized`).
3. **Implementation:** Monitor `hikaricp_connections_pending` (DB bottleneck/leak), client HTTP timeouts (blocking I/O), and `-Djdk.tracePinnedThreads=full` (Java 21 carrier pinning) alongside Grafana dashboards in [`infrastructure/grafana`](infrastructure/grafana).
4. **Failure scenario:** Increasing `server.tomcat.threads.max` blindly from 200 to 2,000 when Postgres has 50 max connections worsens context switching and GC latency without adding DB throughput.
5. **Trade-off:** Sizing pools by Little's Law + fixing unindexed SQL / missing client timeouts resolves root exhaustion permanently vs. masking symptoms with bigger thread pools.

#### 36. How would you combine multiple independent downstream API calls using Mono.zip and display the aggregated response in React?
1. **Concept:** Use **`Mono.zip(m1, m2, m3)`** to run independent non-blocking calls concurrently and emit one aggregated typed DTO when all complete (with `.onErrorResume()` on optional branches).
2. **Architecture:** React fetches 1 aggregated `/reactive/pipeline` endpoint -> Backend executes parallel `WebClient` + `JpaFluxRepository` + ES queries via `Mono.zip` -> returns unified payload -> React updates dashboard state atomically.
3. **Implementation:** [`ReactiveOperatorsSupport`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java) combines `Mono.zip`, `Mono.when`, `Mono.firstWithValue`, `Flux.concat`, `Flux.merge`, `Flux.zip`, exposed via `/reactive/pipeline` in all 6 POCs.
4. **Failure scenario:** If any zipped branch emits `Mono.empty()`, `Mono.zip` short-circuits immediately returning empty and cancelling sibling requests unless `.defaultIfEmpty()` is supplied.
5. **Trade-off:** Parallel `Mono.zip` cuts response latency from `sum(Ti)` to `max(Ti)` at the cost of isolating fallback semantics per branch.

#### 37. Your payment service processes 5,000 concurrent requests, but the database connection pool supports only 100 connections. How would you manage concurrency and backpressure?
1. **Concept:** Enforce **Gateway rate limiting**, **Resilience4j Bulkheads**, **Kafka async buffering**, **fail-fast Hikari `connection-timeout`**, and **Reactor backpressure (`Subscription.request(n)` / `limitRate`)**.
2. **Architecture:** 5,000 reqs -> Redis `RequestRateLimiter` sheds excess bursts (`429`) -> API writes fast to partitioned Kafka topic -> bounded consumers flush batches smoothly into 100 Hikari connections.
3. **Implementation:** API Gateway Redis token bucket + short Hikari `connection-timeout` + [`ReactiveOperatorsSupport`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java) demonstrating pull-based `Subscriber.onSubscribe(s -> s.request(n))` backpressure.
4. **Failure scenario:** Inflating `maximum-pool-size` to 5,000 crashes Postgres memory & lock manager (`O(N^2)` context switches) collapsing total TPS to near zero.
5. **Trade-off:** Fast `429` edge shedding + Kafka queue smoothing preserves predictable p99 latency on committed payments vs. queueing unbounded threads until OOM.

#### 38. Your React application receives live events faster than it can render them. How would you handle event batching, buffering and UI performance?
1. **Concept:** Buffer incoming SSE bursts server-side (`Flux.bufferTimeout`) and client-side (`useRef` queue + `250ms` interval flush wrapped in `startTransition`), capping rendered state to latest N rows.
2. **Architecture:** Stream burst -> `Flux.buffer(n)` -> Browser `EventSource` pushes into `useRef` array -> `setInterval(250ms)` flushes sliced top 100 alerts cleanly inside `React.startTransition` -> virtualized list renders smoothly.
3. **Implementation:** Combine `Flux.buffer` ([`ReactiveOperatorsSupport`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java)) with bounded state updates in `poc-5` React dashboard ([`poc-5-fraud-engine/frontend/UI_AND_HOOKS.md`](poc-5-fraud-engine/frontend/UI_AND_HOOKS.md)).
4. **Failure scenario:** Calling `setState` synchronously on every SSE packet at 1,000 events/sec starves browser main thread and causes unbounded memory leaks.
5. **Trade-off:** 250ms UI batching keeps frame rates at 60 FPS under extreme fraud spikes while trading sub-frame visual granularity for operator responsiveness.


#### 39. A payment transaction involves debit and credit operations across separate services. How would you implement consistency using Saga and compensating transactions?
1. **Concept:** Replace brittle cross-service 2PC locks with an orchestrated **Saga** running local ACID transactions (`HOLD/RESERVE -> CREDIT -> SETTLE`) and deterministic idempotent **compensating transactions** on failure.
2. **Architecture:** Payment API -> [`SagaOrchestrator`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java) runs Step 1 Debit (`RESERVED`) -> Step 2 Credit -> Failure triggers Step 1 Compensation (immutable reversal ledger entry) -> transitions `SagaInstance` to `COMPENSATED`.
3. **Implementation:** Used in [`OnboardingSagaService`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/service/OnboardingSagaService.java), POC 2, POC 4 (`SettlementState`), and POC 6 backed by `saga_instance` + `saga_step_log` durability.
4. **Failure scenario:** Network timeout hits Step 2 after Step 1 committed, or compensation runs twice on retry—must use hold states (`RESERVED`) and idempotent reversal keys.
5. **Trade-off:** Orchestrated Saga gives clear visibility and independent service scalability vs. distributed XA locking, requiring compensation-aware states (`PENDING`, `COMPENSATED`).

#### 40. Your backend publishes a Kafka event after saving a payment. The database commit succeeds, but Kafka publishing fails. How would you solve the dual-write problem?
1. **Concept:** Use the **Transactional Outbox Pattern**: persist the domain entity AND an `OutboxEventEntity` inside the **same local Postgres ACID transaction**, then relay outbox rows asynchronously to Kafka.
2. **Architecture:** `@Transactional` inserts into `payments` + `outbox_events` -> Relay (`Debezium CDC` WAL tailing or `@Scheduled` `FOR UPDATE SKIP LOCKED` publisher) sends to Kafka -> consumers deduplicate via `eventId`.
3. **Implementation:** [`OutboxEventEntity`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaModels.java) persisted atomically alongside business mutations in POC 1/POC 2 before Kafka dispatch via `kafka-common`.
4. **Failure scenario:** Calling `kafkaTemplate.send()` inside `@Transactional` holds DB connections on broker latency, or post-commit failure silently loses events permanently.
5. **Trade-off:** Outbox + idempotent consumers guarantee at-least-once consistency with Postgres commits, adding minor outbox table writes/CDC infra vs. dual-write data drift.

---

### E. Production and Architecture Scenarios

#### 41. After a deployment, React works correctly but Spring Boot APIs return CORS errors. How would you investigate and fix the configuration?
1. **Concept:** CORS headers apply to cross-origin browser calls and preflight `OPTIONS` requests (which carry zero JWTs); permit `OPTIONS` before authentication filters and configure CORS once at Edge Gateway.
2. **Architecture:** Inspect DevTools Network `OPTIONS` response -> verify `Access-Control-Allow-Origin` single exact origin (no duplicate headers, no `*` with credentials) -> fix Gateway `globalcors` and permit `HttpMethod.OPTIONS`.
3. **Implementation:** Centralized under `globalcors` in Gateway [`application.yml`](shared-platform/api-gateway/src/main/resources/application.yml) with `HttpMethod.OPTIONS` permitAll in [`BankingSecurityAutoConfiguration`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java).
4. **Failure scenario:** Setting `Access-Control-Allow-Origin` in BOTH NGINX and Spring Boot emits two comma-joined headers (`url, url`) which browsers reject automatically.
5. **Trade-off:** Serving UI and APIs behind a unified NGINX/Ingress origin (`nginx-ec2.conf`) eliminates cross-origin CORS preflights completely vs. cross-domain rules.

#### 42. A production release introduces a breaking API response change. How would you roll back or maintain compatibility without disrupting users?
1. **Concept:** Combine **Blue-Green / Canary traffic shifting** for rapid sub-5s rollback with backward-compatible **Expand-and-Contract** DTO/schema evolution so N and N-1 versions coexist safely.
2. **Architecture:** Argo/Istio `VirtualService` routes 5% canary -> Prometheus flags 4xx/5xx jump -> flips 100% traffic back to Green pods; meanwhile API adds new fields (`Expand`) without deleting old ones until clients drain (`Contract`).
3. **Implementation:** Kubernetes Helm/Istio descriptors in [`infrastructure/helm`](infrastructure/helm) & [`infrastructure/istio`](infrastructure/istio); additive GraphQL/JSON DTO evolution across POC controllers.
4. **Failure scenario:** Dropping a DB column in Flyway during canary deployment crashes running old Green pods instantly during rollback.
5. **Trade-off:** Zero-downtime Expand-Contract migrations require two release steps but make production rollbacks risk-free.

#### 43. Your application runs in Kubernetes with three Spring Boot replicas. A user is logged in on one replica, but the next request reaches another. How would you handle session management?
1. **Concept:** Enforce completely **stateless pods** (`SessionCreationPolicy.STATELESS` + RS256 JWT verified via JWKS on any replica) and externalize mutable state (rate limits, token revocation, locks) to **Redis**.
2. **Architecture:** K8s Ingress load balances freely across Pod A/B/C -> any pod validates Bearer JWT offline via cached Keycloak JWKS -> shared Redis stores distributed session/rate-limit state.
3. **Implementation:** Stateless security configuration in [`BankingSecurityAutoConfiguration`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java) paired with shared Redis (`docker-compose.yml` / K8s Redis) across Gateway & POC 5.
4. **Failure scenario:** Relying on Ingress sticky-session cookies causes instant session loss whenever rolling upgrades or HPA scale-ins terminate a pod.
5. **Trade-off:** Stateless JWT + external Redis scales linearly across replicas and zones without sticky routing fragility.

#### 44. Your React application needs to show the status of a long-running batch job. How would you design the API, background processing and status notification mechanism?
1. **Concept:** Accept asynchronously via HTTP **`202 Accepted`** returning `{ jobId, statusUrl }`, process on Virtual Threads/Kafka workers writing durable progress to Postgres/Redis, and push updates via SSE or throttled polling.
2. **Architecture:** `POST /batches` -> returns `202 { jobId }` -> worker updates `processedCount/totalCount` & publishes SSE frame -> React `EventSource` + `useKafkaEvents` / `useSagaStatus` / `useApi` shows progress bar cleanly.
3. **Implementation:** Java 21 `Executors.newVirtualThreadPerTaskExecutor()` + durable job entity + `Sinks.Many` SSE stream paired with [`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js).
4. **Failure scenario:** Holding the HTTP connection open synchronously hits Gateway 60s timeout; pod crashes mid-job without lease heartbeat timestamps leave jobs stuck `RUNNING` forever.
5. **Trade-off:** Durable async `202` state survives browser refresh and pod failover vs. fragile synchronous HTTP execution.

#### 45. A transaction succeeds in the database, but the React application receives an error due to a network interruption. How would you reconcile frontend state with backend transaction status?
1. **Concept:** Retain `idempotencyKey` + pending status across network failures, transition UI to `"Verifying Status"`, and query `GET /payments/by-key/{idempotencyKey}` (or safely retry identical idempotent POST).
2. **Architecture:** Network drop on POST -> `idempotencyKey` + `useApi` keeps key -> React polls status endpoint / replays idempotent key -> receives authoritative `COMPLETED` / `COMPENSATED` Saga state -> reconciles UI cleanly.
3. **Implementation:** Persistent `SagaInstance` lookup by `idempotencyKey` ([`SagaOrchestrator`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java)) paired with [`idempotencyKey` + `useApi`](shared-platform/frontend/shared-kit/src/hooks.js).
4. **Failure scenario:** Showing `"Transaction Failed"` immediately on `TypeError: Failed to fetch` tricks users into generating a fresh request and paying twice.
5. **Trade-off:** Explicit `"Uncertain — Verifying"` reconciliation state prevents double payments with minor UX polling overhead.

#### 46. How would you implement distributed tracing across React, API Gateway, Spring Boot services, Kafka and database calls?
1. **Concept:** Propagate **W3C `traceparent` headers** end-to-end from React fetch -> API Gateway -> WebClient/gRPC/Kafka records -> JDBC queries into **OpenTelemetry Collector + Grafana Tempo**.
2. **Architecture:** React adds `traceparent` -> Spring Boot 4 Micrometer Tracing + OTLP exporter auto-instruments HTTP, gRPC, Kafka headers, and DataSource -> MDC logs `[traceId, spanId]` -> Tempo correlates full cross-service waterfall.
3. **Implementation:** Enabled via [`banking-observability`](shared-platform/observability/banking-observability/pom.xml) + `otel-collector` + `tempo` + `grafana` in [`infrastructure/compose/docker-compose.yml`](infrastructure/compose/docker-compose.yml).
4. **Failure scenario:** Async Reactor operators or manual threads drop ThreadLocal trace context (`Hooks.enableAutomaticContextPropagation()` needed), fragmenting one payment across disconnected traces.
5. **Trade-off:** Smart head/tail sampling retains 100% of error & high-latency traces at bounded storage cost vs. expensive 100% trace retention.

#### 47. A new version of your React frontend is deployed, but users still receive cached JavaScript bundles referencing old APIs. How would you handle cache invalidation and deployment compatibility?
1. **Concept:** Serve **`index.html` with `Cache-Control: no-cache`** while caching content-hashed `/assets/*.js` with **`max-age=31536000, immutable`**, and handle `ChunkLoadError` + backward-compatible N-1 APIs cleanly.
2. **Architecture:** Vite outputs `[name].[hash].js` -> NGINX (`nginx-ec2.conf`) sets `no-cache` on `index.html` -> active old tabs detect chunk `404` or `version.json` mismatch and prompt safe reload while backend supports `/api/v1` N-1 contracts.
3. **Implementation:** Vite build config across `poc-1`–`poc-6` frontends + [`nginx-ec2.conf`](infrastructure/aws-ec2/nginx-ec2.conf) + React `ErrorBoundary` chunk-reload recovery.
4. **Failure scenario:** Caching `index.html` causes returning users to fetch deleted old JS chunk URLs returning HTML `404` and white-screening.
5. **Trade-off:** Uncached `index.html` + immutable hashed chunks guarantees fast updates without wiping unsaved active form input forcibly.

#### 48. Your application receives a sudden spike in traffic during salary processing. How would you design rate limiting, load balancing, autoscaling and graceful degradation?
1. **Concept:** Layer **Gateway Redis Rate Limiting**, **Kafka burst smoothing**, **K8s HPA (CPU + Kafka lag metrics)**, **Resilience4j Circuit Breakers**, and **read-offloading to Elasticsearch** to protect core OLTP Postgres.
2. **Architecture:** ALB -> Ingress -> Gateway Redis `RequestRateLimiter` -> Non-critical reporting throttled/cached -> Salary batch queued in Kafka partitioned by `account_id` -> HPA scales consumers smoothly without overwhelming Postgres connection caps.
3. **Implementation:** Gateway `userKeyResolver` ([`BankingGatewayApplication`](shared-platform/api-gateway/src/main/java/com/banking/platform/gateway/BankingGatewayApplication.java)), Resilience4j Circuit Breakers, Kafka partitioning, and [`BankingElasticSearchService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java).
4. **Failure scenario:** Autoscaling 50 extra Spring Boot pods on CPU spike opens 50 x 20 = 1,000 new Hikari connections simultaneously, tipping Postgres over into connection refusal.
5. **Trade-off:** Edge throttling + Kafka smoothing + PgBouncer/bounded pools keep critical salary credits within SLA while non-essential search gracefully degrades.

#### 49. A P1 incident occurs because the payment API has high latency and the fraud service is intermittently unavailable. Explain your troubleshooting, mitigation, communication and RCA approach.
1. **Concept:** Follow disciplined SRE lifecycle: **Triage telemetry, Mitigate user blast radius first (Circuit Breaker / Fallback / Rollback), Communicate cadence, Conduct blameless RCA with automated guardrails**.
2. **Architecture & Action:** Verify Grafana (`Prometheus` + `Tempo`) -> observe `poc2-fraud-precheck-cb` state & latency spans -> force fast fallback (`REVIEW` / degraded threshold) or scale/roll back culprit fraud pod -> update status stakeholders every 15m -> run blameless postmortem + add load test.
3. **Implementation:** Monitor [`BankingCircuitBreakerService.snapshot()`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/resilience/BankingCircuitBreakerService.java), `TaggedCircuitBreakerMetrics` in Prometheus/Grafana, and log incident lifecycle in POC 6 [`ItsmController`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/api/ItsmController.java).
4. **Failure scenario:** Restarting pods blindly destroys heap/thread dump evidence while cold JVM JIT/caches induce a thundering-herd retry collapse.
5. **Trade-off:** Automated Circuit Breaker fallback prioritizes payment availability during fraud degradation while funneling uncertain transactions into POC 5 async review.

#### 50. You are asked to design a complete digital banking platform using React, Spring Boot, Kafka, PostgreSQL, Redis, WebFlux and Kubernetes. Explain the architecture, security boundaries, transaction consistency, observability and deployment strategy.
1. **Concept:** Architect a domain-driven microservices suite uniting **Edge OAuth2 Gateway**, **Virtual-Thread + WebFlux Domain Services**, **PostgreSQL + Transactional Outbox + Kafka**, **Redis state/rate-limiting**, **Elasticsearch**, and **GitOps Kubernetes**.
2. **Architecture:** React 19 + Zustand 5 SPAs -> NGINX/Ingress -> WebFlux Gateway (JWKS JWT, Redis Rate Limit, Resilience4j CB) -> POC 1–6 Services (REST + gRPC + GraphQL + SSE + `JpaFluxRepository` + `WebClient` + ES) -> Isolated Postgres DBs + Kafka + Redis -> OTel Collector -> Tempo/Prometheus/Grafana.
3. **Implementation:** Fully realized in [`shared-platform`](shared-platform) (`jwt-security`, `saga-orchestrator`, `kafka-common`, `camel-common`, `banking-observability`, `api-gateway`), `poc-1`–`poc-6`, and [`infrastructure`](infrastructure) (`k8s`, `helm`, `istio`, `compose`, `aws-ec2`).
4. **Failure scenario:** Cross-service synchronous RPC chains without timeouts/circuit breakers or a single shared DB schema turn any single POC outage into a platform-wide meltdown.
5. **Trade-off:** Bounded service autonomy, Saga + Outbox consistency, and multi-layer observability maximize resilience and scale at higher DevOps & operational discipline cost.


---

## Section 2 – React: 30 Advanced Questions

### A. React Fundamentals and Rendering

#### 51. Explain the React reconciliation process. How does the Virtual DOM help React determine what needs to change?
1. **Concept:** Reconciliation diffs the previous and next React Fiber trees in O(n) heuristics (same element type reuses Fiber/DOM node; different type unmounts & remounts subtree; `key` matches sibling lists across reorders).
2. **Architecture:** State change schedules Fiber work -> **Render Phase** builds alternate `workInProgress` Fiber tree & computes `flags` (`Placement`, `Update`, `Deletion`) interruptibly -> **Commit Phase** applies minimal DOM mutations synchronously.
3. **Implementation:** All 6 POC React 19 UIs ([`COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md`](COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md)) keep stable JSX element types and unique domain IDs (`accountId`, `paymentId`, `incidentId`) as list `key` props.
4. **Failure scenario:** Changing wrapper element types conditionally (`<div>` vs `<span>`) or generating random `key={Math.random()}` destroys DOM focus, resets internal state, and forces full subtree rebuilds every render.
5. **Trade-off:** Fiber Virtual DOM diffing trades small JS object memory/traversal overhead for declarative UI predictability and batched minimal DOM writes vs. manual imperative DOM updates.

#### 52. What is the difference between controlled and uncontrolled components? When would you choose each?
1. **Concept:** **Controlled** inputs derive value strictly from React state (`value={v}` + `onChange`) providing instant per-keystroke control, whereas **uncontrolled** inputs hold value inside the DOM (`defaultValue` + `useRef`) and read on submit.
2. **Architecture:** Financial payment forms needing live masking, cross-field balance checks, and server error binding use Controlled components; large dynamic forms or file inputs (`<input type="file">`, always uncontrolled) use Uncontrolled/`useRef`.
3. **Implementation:** Controlled React Hook forms in `poc-1` Onboarding & `poc-2` Payment Transfer UIs validate deposit/amount rules live before dispatch.
4. **Failure scenario:** Switching `value` from `undefined` to a string triggers React's controlled/uncontrolled mismatch warning and breaks input sync; heavy controlled 200-field tables lag typing if top-level state re-renders the entire tree.
5. **Trade-off:** Controlled forms maximize validation & UI synchronization vs. uncontrolled DOM refs which maximize raw typing speed on massive forms (`react-hook-form`).

#### 53. Explain the difference between `useState`, `useReducer` and `useRef`. Give practical use cases.
1. **Concept:** `useState` manages independent reactive values triggering re-render; `useReducer` centralizes complex multi-action state transitions via pure reducer; `useRef` holds a mutable `.current` box persisting across renders **without** triggering re-render.
2. **Architecture:** Use `useState` for toggles/inputs, `useReducer` for multi-step KYC Saga wizards/complex filters, and `useRef` for `AbortController` instances, timers, previous values, DOM focus, and synchronous double-submit locks.
3. **Implementation:** [`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js) uses `useRef` for mounted/abort guards & idempotency mutexes while Zustand/React hooks manage reactive dashboard state.
4. **Failure scenario:** Storing mutable state that UI displays inside `useRef` fails to update rendered pixels; putting `AbortController` or timer IDs inside `useState` triggers redundant renders on every setup.
5. **Trade-off:** `useReducer` makes complex state machines unit-testable outside React vs. `useState` simplicity for isolated primitives.

#### 54. What happens when a React component's state changes? Explain rendering, reconciliation and commit phases.
1. **Concept:** Calling `setState` enqueues an update on the Fiber node and schedules three distinct phases: **Render** (pure JS computation building new Fiber tree), **Reconciliation** (diffing old vs new Fibers), and **Commit** (mutating DOM, running `useLayoutEffect`, then passively scheduling `useEffect`).
2. **Architecture:** Event handler -> React 18/19 automatic batching groups multiple `setState` calls into 1 render -> Render Phase can pause/abort in Concurrent Mode -> Commit Phase executes atomically (`BeforeMutation -> Mutation -> Layout`), followed after browser paint by `useEffect`.
3. **Implementation:** Pure render functions in [`shared-kit/src/components.jsx`](shared-platform/frontend/shared-kit/src/BankingShell.jsx) keep side effects strictly inside `useEffect` / event handlers so interruptible Concurrent rendering never duplicates side effects.
4. **Failure scenario:** Mutating arrays/objects in-place (`items.push(x); setItems(items)`) fails `Object.is(prev, next)` bailout check so React skips re-rendering completely; calling side effects during Render fires them twice in StrictMode/Concurrent interruptions.
5. **Trade-off:** Separating interruptible Render from synchronous Commit prevents torn half-rendered UI while enabling non-blocking `startTransition` priority lanes.

#### 55. Why should array indexes generally not be used as keys when rendering dynamic lists?
1. **Concept:** React uses `key` to pair Fiber state/DOM across renders; array index changes whenever items are inserted, deleted, or sorted, causing React to attach Item A's local state/focus/animation to Item B.
2. **Architecture:** Reorder list `[PayA, PayB]` -> `[PayB, PayA]` with `key={idx}` -> React sees `key=0` stayed in place and mutates `PayA`'s DOM into `PayB` while leaving child `<input>` values or checkbox state misaligned.
3. **Implementation:** Every `<table>` / alert stream row in `poc-1`–`poc-6` binds stable server identifiers (`key={tx.paymentId}`, `key={caseItem.caseId}`, `key={inc.incidentId}`).
4. **Failure scenario:** Deleting row #0 in an approval queue keyed by index leaves row #1 carrying row #0's entered "Rejection Reason" comment text—a severe banking data-integrity bug.
5. **Trade-off:** Stable entity ID keys guarantee exact Fiber identity matching vs. index keys which are safe *only* for static, immutable, never-reordered lists.

#### 56. Explain the difference between `React.memo`, `useMemo` and `useCallback`.
1. **Concept:** `React.memo(Comp)` skips re-rendering a child component if its props shallow-compare equal; `useMemo(() => compute(), deps)` memoizes a computed **value**; `useCallback(fn, deps)` memoizes a **function reference** across renders.
2. **Architecture:** Memoizing a child (`React.memo(LedgerTable)`) fails unless parent stabilizes passed object/array props (`useMemo`) and event handlers (`useCallback`) so `Object.is` prop checks pass.
3. **Implementation:** Wrap heavy calculation selectors / filtered dataset memos with `useMemo` and shared callbacks passed to memoized panels with `useCallback` across `poc-1`–`poc-6`.
4. **Failure scenario:** Wrapping every trivial component and `() => setOpen(true)` in `useCallback` without `React.memo` on the child adds closure memory + dependency comparison overhead for zero skipped renders.
5. **Trade-off:** Targeted memoization around expensive tables/charts & stable Context values yields big wins vs. blanket premature memoization that obscures code and complicates dependencies.

#### 57. How would you prevent unnecessary re-renders in a large enterprise React application?
1. **Concept:** Fix re-renders structurally first (**state colocation**, **children composition**, **atomic Zustand selectors**), then apply targeted **`React.memo`**, **Context splitting**, and **list virtualization**.
2. **Architecture:** Push fast-changing state (search box, hover, SSE tick) down into leaf components; split Context into `StateContext` and stable `DispatchContext`; subscribe Zustand components to single slices (`useStore(s => s.balance)`).
3. **Implementation:** All 6 POCs use **Zustand 5** atomic selectors + focused [`shared-kit`](shared-platform/frontend/shared-kit/src/hooks.js) hooks rather than a single giant top-level `useState` Context provider.
4. **Failure scenario:** Storing `auth + notifications + liveTicker` in one root `AppContext` re-renders every page and form input in the bank portal on every 1-second SSE tick.
5. **Trade-off:** Structural colocation + Zustand slice selectors eliminate root cascades cleanly without littering every component with fragile `React.memo` comparators.

#### 58. What are stale closures in React hooks? How can they cause bugs in asynchronous operations?
1. **Concept:** A hook callback captures variables (`state`, `props`) from the render closure in which it was created; when timers, SSE listeners, or async promises execute later, they read obsolete captured values unless dependencies are refreshed or `useRef` / functional updaters are used.
2. **Architecture:** `useEffect(() => { const id = setInterval(() => setCount(count + 1), 1000); }, [])` permanently closes over initial `count = 0`, resetting count to `1` every second forever.
3. **Implementation:** Use functional state updates (`setEvents(prev => [evt, ...prev])`), accurate `useEffect` dependency arrays, or `latestCallbackRef.current` inside long-lived `EventSource` listeners ([`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js)).
4. **Failure scenario:** WebSocket/SSE fraud handler closes over initial `activeAccountFilter = "ALL"`, silently filtering alerts against stale account criteria after the analyst switches accounts.
5. **Trade-off:** Functional updaters & `useEffectEvent`/ref-latest pattern keep long-lived subscriptions fresh without tearing down and reconnecting SSE sockets on every state change.

#### 59. Explain `useEffect` dependency management. What problems can occur with missing or incorrect dependencies?
1. **Concept:** Every reactive value read inside `useEffect` must appear in its dependency array (or be removed via functional updater / moved inside effect) so effects stay synchronized with state over time.
2. **Architecture:** Missing dependencies cause **stale closures** (wrong query params/tokens sent); overly unstable dependencies (inline object literals `{}` / recreated functions) trigger **infinite fetch/render loops**.
3. **Implementation:** Enforce `eslint-plugin-react-hooks` (`exhaustive-deps`), extract primitive keys (`customerId`, `page`) for effects, and return cleanup functions (`() => ac.abort()`, `clearInterval`) in [`shared-kit`](shared-platform/frontend/shared-kit/src/hooks.js).
4. **Failure scenario:** Suppressing `exhaustive-deps` to "run only once" leaves `accountId` prop changes ignored when a user clicks between two customer accounts on the same route component.
5. **Trade-off:** Keeping effects strictly synchronized to primitive dependencies (or migrating server state to query hooks) guarantees correctness across route transitions.

#### 60. What is the difference between `useEffect` and `useLayoutEffect`?
1. **Concept:** `useEffect` runs asynchronously **after** the browser paints pixels (non-blocking), whereas `useLayoutEffect` runs **synchronously right after DOM mutation before paint**, blocking visual presentation until complete.
2. **Architecture:** Render -> DOM updated -> `useLayoutEffect` measures `getBoundingClientRect()` / adjusts tooltip scroll synchronously -> Browser paints single flicker-free frame -> `useEffect` fires network fetches/subscriptions.
3. **Implementation:** Use `useEffect` for 99% of API calls, polling, and SSE streams (`shared-kit/src/hooks.js`), reserving `useLayoutEffect` strictly for DOM measurement (popover positioning, auto-scroll anchors).
4. **Failure scenario:** Placing slow synchronous loops in `useLayoutEffect` freezes browser frame rendering (INP/jank spikes); using `useEffect` to reposition tooltips causes visible single-frame UI flicker/jump, and `useLayoutEffect` warns during SSR.
5. **Trade-off:** Defaulting to `useEffect` preserves smooth paint latency, invoking `useLayoutEffect` only when pre-paint layout geometry must be reconciled.

---

### B. Hooks, State Management and Architecture

#### 61. How would you create a reusable custom hook for API calls with loading, error and cancellation handling?
1. **Concept:** Encapsulate `{ data, loading, error, refetch }` state transitions around **`AbortController`** cancellation, unmount/race guards (`activeRequestId`), and standardized error normalization.
2. **Architecture:** Component passes `(fetcherFn, deps)` -> hook aborts prior request on dependency change/unmount -> ignores stale aborted errors (`AbortError`) -> handles only latest response.
3. **Implementation:** Patterned directly in [`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js) (`useApi`, `useSagaStatus` / `useApi`, `idempotencyKey` + `useApi`, `EventSource` + `useKafkaEvents`) reused across all 6 POCs.
4. **Failure scenario:** Component unmounts mid-flight or user switches tabs quickly and old slow response resolves, calling `setData` with wrong customer's payload.
5. **Trade-off:** Custom lightweight `shared-kit` hooks keep zero third-party bundle overhead for focused POCs vs. TanStack Query when normalized multi-component cache invalidation & background SWR are needed.

#### 62. What is the difference between Context API, Redux Toolkit and Zustand? When would you use each?
1. **Concept:** **Context API** is dependency injection (re-renders all consumers on value reference change); **Redux Toolkit** provides strict centralized immutable reducers, middleware & time-travel DevTools; **Zustand** offers minimal unopinionated external store with fine-grained slice selectors (`useStore(s => s.field)`).
2. **Architecture:** Context for low-frequency globals (`AuthSession`, `Theme`); Zustand 5 for high-frequency shared client/UI state across decoupled modules; Redux Toolkit for massive teams needing strict action auditing/undo-redo; Server State (`TanStack Query` / hooks) for API data.
3. **Implementation:** All 6 POC frontends standardize on **Zustand 5** + React 19 Hooks ([`COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md`](COMPLETE_UI_REACT_HOOKS_ARCHITECTURE.md)), avoiding Redux boilerplate and Context re-render storms.
4. **Failure scenario:** Treating React Context as a high-frequency store for streaming fraud events triggers whole-app lag; stuffing server cache manually into Redux duplicates stale fetch logic.
5. **Trade-off:** Zustand delivers Redux-grade atomic selector performance with ~1KB footprint vs. RTK's strict enterprise conventions & DevTools ecosystem.

#### 63. How would you manage shared state between unrelated components without introducing unnecessary global state?
1. **Concept:** Match scoping to ownership: **lift state** to closest common ancestor, compose via **children/render props**, sync shareable filters in **URL Search Params**, or use **scoped Context / query cache** instead of a permanent root singleton.
2. **Architecture:** URL query (`?accountId=ACC-1&status=OPEN`) shares filter state between Sidebar & Table cleanly -> survives refresh/bookmarking -> Domain stores remain scoped to active feature routes.
3. **Implementation:** Feature-scoped Zustand stores (`poc-1`–`poc-6`) + shared `shared-kit` hooks decouple unrelated views without polluting global app namespace.
4. **Failure scenario:** Dumping modal `isOpen`, table sort, and wizard drafts into permanent global Redux state leaks stale form data when navigating to new workflows.
5. **Trade-off:** URL state + scoped stores keeps state clean and garbage-collected on route exit vs. giant global stores whose lifecycle never resets.

#### 64. How would you implement optimistic UI updates and rollback when an API request fails?
1. **Concept:** Snapshot current verified state before mutation, immediately patch UI optimistically for instant perceived latency, and roll back cleanly to snapshot (plus alert user) if backend rejects.
2. **Architecture:** Analyst clicks "Acknowledge Alert" (`poc-6` / `poc-5`) -> Save `previousList` -> Update Zustand item to `ACKNOWLEDGED` -> Call `POST /ack` -> On HTTP failure/timeout: restore exact `previousList` + show retry toast.
3. **Implementation:** Implement inside Zustand action / `onMutate -> onError rollback -> onSettled refetch` cleanly for non-financial UI toggles; **never** apply optimistic balance updates on monetary transfers until server Saga confirms!
4. **Failure scenario:** Concurrent optimistic updates on the same list blindly overwrite `previousList`, rolling back mutation #2 incorrectly when mutation #1 fails, OR optimistically showing `$10,000` credited before fraud/balance checks fail.
5. **Trade-off:** Optimistic UX feels instantaneous for triage/workflow actions (`ITSM`, `notes`) while strict pessimistic confirmation remains mandatory for core financial balances.

#### 65. How would you prevent memory leaks caused by subscriptions, timers and asynchronous operations?
1. **Concept:** Every side effect started in `useEffect` (SSE `EventSource`, WebSocket, `setInterval`, `ResizeObserver`, `fetch`) **must** return an explicit deterministic teardown cleanup function closing connections and cancelling work.
2. **Architecture:** Mount -> `const es = new EventSource(url)` -> Unmount/Dep change -> `return () => { es.close(); clearInterval(id); ac.abort(); }` releases DOM/closure references immediately for GC.
3. **Implementation:** `EventSource` + `useKafkaEvents`, `useSagaStatus` / `useApi`, and `useApi` in [`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js) strictly close `EventSource` and clear intervals on unmount.
4. **Failure scenario:** Navigating repeatedly across dashboards leaves orphaned `EventSource` sockets open hitting browser's 6-connection HTTP/1.1 limit and leaking detached component closures in heap.
5. **Trade-off:** Pairing strict `useEffect` cleanup functions with StrictMode mount->unmount->remount dev testing catches leaks instantly before production.


#### 66. Explain how React Strict Mode behaves in development and why some effects may appear to execute twice.
1. **Concept:** In development only, `<React.StrictMode>` intentionally double-invokes pure render functions and runs an extra **mount -> cleanup -> remount** cycle on `useEffect` to surface impure renders and missing cleanup logic early.
2. **Architecture:** Dev boot -> Mount effect runs -> Cleanup runs immediately -> Remount effect runs -> Production build executes only once cleanly.
3. **Implementation:** Kept enabled in all 6 POC `main.jsx` entry points; hooks in [`shared-kit/src/hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js) handle cleanup idempotently (`ac.abort()`, `es.close()`).
4. **Failure scenario:** Removing `<StrictMode>` to "fix" duplicate API calls hides missing `AbortController` / `EventSource.close()` bugs that later cause race conditions and memory leaks in production.
5. **Trade-off:** Keeping StrictMode enabled costs zero in production while enforcing component purity and cleanup resilience during development.

#### 67. How would you implement lazy loading and code splitting in a large React application?
1. **Concept:** Split routes and heavy optional widgets (PDF viewers, chart bundles, admin tools) via dynamic `import()` + `React.lazy()` + `<Suspense>` so initial FCP/LCP loads minimal JS.
2. **Architecture:** Main bundle holds Shell + Auth + Home route -> Route transitions trigger Vite chunk prefetch/download -> `<Suspense fallback={<Skeleton />}>` renders gracefully inside an `<ErrorBoundary>`.
3. **Implementation:** Vite Rollup `manualChunks` (`react-vendor`, `shared-kit`) + route-level `React.lazy(() => import('./AdminPanel'))` paired with `<ErrorBoundary>` for network `ChunkLoadError` recovery.
4. **Failure scenario:** Over-splitting tiny 2KB components creates HTTP waterfall latency; forgetting `<ErrorBoundary>` crashes the app when a mid-deploy user requests an invalidated chunk hash.
5. **Trade-off:** Route-based + heavy-library splitting cuts initial download size 60–75% cleanly without micro-chunk HTTP overhead.

#### 68. What is React Suspense? Explain its use in lazy loading and supported asynchronous rendering patterns.
1. **Concept:** `<Suspense fallback={...}>` coordinates asynchronous boundaries declaratively: when any descendant throws a pending Promise (code chunk via `React.lazy`, React 19 `use(promise)`, or Suspense-enabled cache), React shows `fallback` cleanly and resumes once resolved.
2. **Architecture:** Outer `<ErrorBoundary>` -> `<Suspense>` boundary -> `React.lazy` route + `useTransition` so navigating between tabs keeps showing old screen slightly longer instead of jarring spinner flashes.
3. **Implementation:** Wrap dynamic route panels and React 19 `use()` async boundaries inside `<Suspense>` alongside `shared-kit` skeleton components.
4. **Failure scenario:** Creating a new uncached Promise directly inside render (`use(fetch(...))`) triggers an infinite Suspense loop because every retry creates a fresh pending Promise.
5. **Trade-off:** Suspense centralizes loading states without boolean `isLoading` prop drilling while requiring stable cached Promises / framework data adapters.

#### 69. How would you implement error boundaries? Which types of errors do they not catch?
1. **Concept:** Error Boundaries are class components implementing `static getDerivedStateFromError(error)` and `componentDidCatch(error, info)` that catch render/lifecycle/constructor exceptions below them; they **do NOT catch** async errors (`setTimeout`, Promises), event handlers (`onClick`), SSR errors, or errors inside the boundary itself.
2. **Architecture:** Place coarse root `<ErrorBoundary>` (full-page reload + trace log) and granular per-widget `<ErrorBoundary>` (isolated retry button so broken chart never breaks Payments).
3. **Implementation:** Implemented [`BankingErrorBoundary`](shared-platform/frontend/shared-kit/src/BankingShell.jsx) (`getDerivedStateFromError`, `componentDidCatch`, Retry reset) + `React.lazy`/`<Suspense>` `LazySagaTimeline` + `AbortController` `try/catch` in [`hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js).
4. **Failure scenario:** Assuming an `<ErrorBoundary>` catches `onClick={async () => ...}` uncaught rejections leaves broken buttons failing silently.
5. **Trade-off:** Granular widget boundaries isolate blast radius cleanly vs. single top-level boundary crashing the whole portal on minor widget faults.

#### 70. How would you design a reusable component library for an enterprise banking application?
1. **Concept:** Build a tree-shakeable, accessibility-first (`WAI-ARIA`), theme-tokenized package separating **headless behavior/hooks**, **primitive UI components**, and **domain widgets**, documented with Storybook & visual/unit tests.
2. **Architecture:** Monorepo workspace (`@banking/shared-kit` -> `poc-1`–`poc-6`) exposing design tokens (CSS variables), accessible primitives (`Modal`, `Button`, `DataTable`), API client, and standard React hooks.
3. **Implementation:** Already established in [`shared-platform/frontend/shared-kit`](shared-platform/frontend/shared-kit/UI_AND_HOOKS.md) providing unified `apiClient`, `hooks.js`, and shared styling/components consumed by all 6 POCs.
4. **Failure scenario:** Tightly coupling domain business logic (`formatKycRule`) inside shared `<Input>` primitives breaks reuse and bloats bundle size across apps.
5. **Trade-off:** Composition (`children`, headless hooks) + CSS custom properties enable multi-brand banking themes and strict WCAG compliance vs. rigid monolithic prop-heavy components.

---

### C. Performance, Security and Advanced Features

#### 71. How would you profile a React application that takes five seconds to render a dashboard?
1. **Concept:** Measure sequentially: **Network waterfall** (TTFB, payload MB), **React DevTools Flamegraph / Ranked Profiler** ("Why did this render?"), and **Chrome Performance tab** (Long Tasks >50ms, forced reflows, JS parse).
2. **Architecture:** Isolate whether 5s is API wait (backend N+1 / sequential calls -> `Mono.zip`), JS bundle parse (missing code-splitting), excessive re-renders (Context cascade), or massive DOM size (10,000 rows -> virtualization).
3. **Implementation:** Fix network first (`gzip`, BFF `Mono.zip`, ES pagination), eliminate wasted renders via Zustand selectors & `React.memo`, virtualize large tables, and validate INP/LCP in Web Vitals.
4. **Failure scenario:** Optimizing micro `useMemo` hooks for 2ms savings while unpaginated API payloads + layout thrashing consume 4,800ms.
5. **Trade-off:** Data-driven Flamegraph + Network profiling targets true bottlenecks first vs. blind guesswork micro-optimizations.

#### 72. What is the difference between client-side rendering, server-side rendering and static rendering?
1. **Concept:** **CSR** downloads minimal HTML and renders/fetches entirely in browser (best for authenticated portals); **SSR** renders HTML per-request on Node/Edge for fast FCP & SEO then hydrates JS; **SSG** pre-builds static HTML at deploy time for public marketing/docs.
2. **Architecture:** Authenticated POC banking dashboards run CSR behind NGINX + Keycloak (`poc-1`–`poc-6` Vite apps), while public rate pages/docs benefit from SSG/SSR.
3. **Implementation:** All 6 POC frontends deploy ultra-fast CSR Vite bundles served via NGINX (`nginx-ec2.conf`) caching immutable hashed assets globally.
4. **Failure scenario:** Caching personalized SSR HTML on a shared CDN leaks Customer A's balances to Customer B (`Cache-Control` mistake); hydration mismatches break interactive buttons.
5. **Trade-off:** CSR avoids Node SSR compute cost, hydration bugs, and CDN PII leak hazards for authenticated banking apps while trading initial unauthenticated SEO crawlability.

#### 73. How would you prevent XSS when rendering dynamic HTML in React?
1. **Concept:** Default to safe JSX text interpolation (`{value}`), sanitize any unavoidable rich HTML strictly via **DOMPurify**, forbid dynamic `href="javascript:..."` protocols, and lock down **Content Security Policy (`CSP`)**.
2. **Architecture:** Backend escapes/sanitizes persisted markup -> React enforces JSX auto-escaping or `DOMPurify.sanitize(html)` -> HTTP response sets `Content-Security-Policy: default-src 'self'; object-src 'none'`.
3. **Implementation:** Zero `dangerouslySetInnerHTML` across `poc-1`–`poc-6` (`components.jsx`); URL validator ensures external links begin strictly with `http:`/`https:`.
4. **Failure scenario:** Injecting unvalidated `<a href={userUrl}>` allows `javascript:alert(document.cookie)` execution without ever using `dangerouslySetInnerHTML`.
5. **Trade-off:** CSP + DOMPurify + URL protocol whitelist close DOM-XSS vectors cleanly with negligible runtime cost.

#### 74. Explain event delegation and how React handles events through its event system.
1. **Concept:** Instead of attaching thousands of native DOM listeners on every row/button, React attaches delegated listeners at the **root container** (`createRoot`), dispatching normalized **`SyntheticEvent`** objects down/up the Fiber tree.
2. **Architecture:** Native browser event bubbles to React root -> React maps DOM target to Fiber node -> simulates capture (`onClickCapture`) & bubble (`onClick`) phases matching React tree (even across Portals!) -> runs handlers with automatic batching.
3. **Implementation:** Table row actions and modal dialogs (`createPortal`) in `poc-1`–`poc-6` rely cleanly on React 19 root event delegation.
4. **Failure scenario:** Calling `e.stopPropagation()` on a native `document.addEventListener` vs React `onClick` behaves subtly differently because React 17+ delegates at `#root`, not `document`; non-bubbling events (`scroll`) have special handling.
5. **Trade-off:** Root event delegation dramatically cuts memory usage and listener setup cost for 1,000+ DOM nodes vs. per-node manual `addEventListener`.

#### 75. How would you implement an accessible modal with keyboard navigation, focus management and screen-reader support?
1. **Concept:** Render via `createPortal`, set `role="dialog"`, `aria-modal="true"`, `aria-labelledby`, trap `Tab`/`Shift+Tab` inside focusable elements, close on `Escape`, mark background `inert`/`aria-hidden`, and **restore focus to trigger element on close**.
2. **Architecture:** Open modal -> save `triggerRef = document.activeElement` -> move focus into modal -> trap keyboard loop -> close (`Esc`/Backdrop) -> `triggerRef.current.focus()`.
3. **Implementation:** Encapsulate accessible `<ConfirmDialog>` / modal primitive inside [`shared-kit/src/components.jsx`](shared-platform/frontend/shared-kit/src/BankingShell.jsx) so all 6 POCs inherit WCAG 2.1 AA compliance automatically.
4. **Failure scenario:** Keyboard user tabs out of the modal into hidden background forms (`poc-2` Transfer Submit button) accidentally triggering payments behind an open overlay.
5. **Trade-off:** Using native HTML `<dialog>` / tested headless primitive (or `inert` attribute) guarantees strict screen-reader & focus-trap behavior vs. fragile hand-rolled `div` overlays.

#### 76. How would you implement infinite scrolling while avoiding duplicate API requests and excessive memory usage?
1. **Concept:** Pair **`IntersectionObserver`** sentinel detection with **in-flight request mutex + keyset cursor deduplication**, and cap/virtualize DOM nodes (`windowing`) so 50,000 scrolled items never crash the tab.
2. **Architecture:** Sentinel enters viewport -> check `!loading && hasMore` -> fetch `GET /tx?cursor=...` -> merge deduplicated IDs into normalized list -> virtualizer renders only visible viewport window.
3. **Implementation:** Combine cursor pagination API responses with `IntersectionObserver` + `Set` ID deduplication + virtualized table container in ledger views.
4. **Failure scenario:** Attaching raw `window.onscroll` fires dozens of duplicate requests before first page arrives, while appending 20,000 DOM `<tr>` nodes exhausts browser RAM.
5. **Trade-off:** `IntersectionObserver` + cursor dedup + DOM virtualization keeps memory O(1) vs. unbounded DOM lists, with keyboard-accessible "Load More" fallback for footer reachability.

#### 77. Explain React 18/19 concurrent rendering concepts and their practical implications.
1. **Concept:** Concurrent rendering lets React **interrupt, pause, or prioritize** non-urgent Fiber renders (`useTransition`, `useDeferredValue`) behind urgent user interactions (typing, clicks) while committing only complete consistent UI frames.
2. **Architecture:** User types into filter -> `setInput(val)` updates urgently (16ms responsiveness) -> `startTransition(() => setFilter(val))` renders heavy 500-row table interruptibly in background without freezing keystrokes.
3. **Implementation:** All 6 POCs run `react: ^19.0.0` with `ReactDOM.createRoot(...)`, enabling automatic batching across promises/timeouts, `useTransition`, and `useDeferredValue`.
4. **Failure scenario:** Reading/mutating shared external mutable variables during an interrupted render causes **tearing**; use `useSyncExternalStore` (Zustand 5 does this internally!) to stay tear-free.
5. **Trade-off:** Concurrent transitions improve Input-to-Next-Paint (INP) dramatically on CPU-bound views while demanding pure render functions.

#### 78. What are React Server Components? How are they different from traditional client components?
1. **Concept:** **RSCs** run strictly on the server (zero JS shipped to client bundle!) querying DBs/internal APIs directly and streaming serialized UI trees (`Flight` payload), whereas **Client Components (`'use client'`)** hydrate in the browser supporting hooks (`useState`, `useEffect`) and event listeners.
2. **Architecture:** RSC renders non-interactive layout/shell + initial data securely on server -> passes JSON props down to compact `'use client'` interactive islands (forms, SSE fraud tickers).
3. **Implementation:** While this Vite + NGINX banking deployment uses static SPA Client Components cleanly decoupled from Spring Boot REST/gRPC/GraphQL APIs, Next.js BFF migrations place public shells in RSCs and keep `useAuth` / `useOAuth2`/`EventSource` inside `'use client'` boundaries.
4. **Failure scenario:** Importing a `'use client'` module containing hooks or non-serializable callbacks (`fn` props) wrongly across server boundaries breaks RSC serialization.
5. **Trade-off:** RSC slashes bundle size and server waterfall for content/BFF portals, whereas standalone Vite CSR deploys infinitely simply on S3/NGINX beside Spring Boot microservices.

#### 79. How would you implement form validation for a complex multi-step application with conditional fields and backend validation?
1. **Concept:** Drive step state and cross-field rules via a **unified schema/reducer** (preserving step drafts cleanly), validate client UX eagerly per step (`onBlur`), re-validate full payload server-side (`@Valid` + business rules), and map backend `fieldErrors` directly back to owning step tabs.
2. **Architecture:** Step 1 (KYC) -> Step 2 (Corporate/Retail conditional fields) -> Step 3 (Review) -> `POST /onboarding` returns `400 { fieldErrors: { "kyc.taxId": "Invalid" } }` -> Form navigates back & highlights exact field + error.
3. **Implementation:** Pair frontend step validation hooks with Spring `@Valid` [`OnboardRequest`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java) + `OnboardingSagaService` server invariants.
4. **Failure scenario:** Unmounting Step 1 inputs clears entered values on Next unless state lives above step views; skipping server re-validation lets manipulated payloads bypass hidden conditional rules.
5. **Trade-off:** Schema-driven state hoisted above step panels ensures draft persistence and symmetric client/server error mapping.

#### 80. How would you test a React application using React Testing Library? Explain the difference between unit, integration and end-to-end testing.
1. **Concept:** Test **behavior as a user experiences it** via semantic queries (`getByRole`, `getByLabelText`) rather than internal state/implementation details: **Unit** tests isolated hooks/pure logic, **Integration** tests multi-component flows with MSW mocked HTTP, and **E2E** (Playwright) verifies real browser + live backend.
2. **Architecture:** Pyramid: Fast **Vitest + RTL (`userEvent`) + MSW** mocking Gateway JSON/SSE in CI PRs -> Critical banking happy/failure journeys verified end-to-end with **Playwright** against containerized stack.
3. **Implementation:** Pure functions/Zustand stores & hooks tested in isolation; UI flows rendered cleanly via `@testing-library/react` asserting accessible labels, loading indicators, and error alerts (`role="alert"`).
4. **Failure scenario:** Querying fragile CSS class names or asserting internal hook call counts creates brittle tests that pass while broken buttons are actually unclickable (`pointer-events: none`).
5. **Trade-off:** High-signal RTL integration tests + Playwright smoke flows catch real regressions far better than 100% shallow unit mocks.


---

## Section 3 – Java 17 and Java 21: 50 Advanced Questions

### A. Java 17 Language and Platform Features

#### 81. What are sealed classes and interfaces in Java 17? How do they restrict inheritance, and where would you use them in enterprise applications?
1. **Concept:** `sealed interface/class X permits A, B, C` constrains all permitted subtypes explicitly (requiring subtypes to be `final`, `sealed`, or `non-sealed`), giving closed algebraic domain hierarchies and compiler-checked exhaustive pattern matching.
2. **Architecture:** Model fixed domain states (`PaymentEvent`, `FraudDecision`, `SettlementOutcome`, `SagaStepResult`) cleanly so callers cannot silently add unpredicted subclasses.
3. **Implementation:** Used in domain event/state modeling paired with Java 21 `switch` exhaustiveness across [`SagaModels`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaModels.java) and POC 2/4/5 state machines.
4. **Failure scenario:** Declaring an unconstrained `non-sealed` subtype unnecessarily reopens the hierarchy and breaks strict compiler exhaustiveness guarantees down the road.
5. **Trade-off:** Closed sealed ADTs prevent invalid domain states at compile time vs. traditional open interfaces used for external plugin SPI extension points.

#### 82. Explain pattern matching for `instanceof`. How does it simplify type checking and casting?
1. **Concept:** Pattern matching (`if (obj instanceof PaymentResult r && r.approved())`) fuses the `instanceof` test, scoped pattern variable declaration, and cast cleanly with flow-scoping rules.
2. **Architecture:** Simplifies Jackson/polymorphic event handlers, exception translation in `@RestControllerAdvice`, and Elasticsearch generic map parsing (`if (hitsWrapperObj instanceof Map<?, ?> hitsWrapper)`).
3. **Implementation:** Directly used inside [`BankingElasticSearchService.extractHits`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java) to safely unwrap nested ES JSON responses without redundant casts.
4. **Failure scenario:** Misunderstanding flow scoping (`if (!(x instanceof String s)) return; use(s);` works vs `||` short-circuiting where `s` is not definitely assigned) trips devs moving from manual casts.
5. **Trade-off:** Eliminates boilerplate `ClassCastException` risks cleanly with zero runtime overhead over explicit bytecode checks.

#### 83. What are records in Java? Explain their generated methods, immutability characteristics and limitations.
1. **Concept:** `record Name(T a, U b)` defines a transparent **shallowly immutable** data carrier generating private `final` fields, canonical constructor, accessors (`a()`, not `getA()`), and value-based `equals`, `hashCode`, `toString`.
2. **Architecture:** Ideal for REST/GraphQL DTOs, reactive stream events, Saga summaries, and Elasticsearch documents (`ElasticBankingDocument`) traveling safely across Virtual Threads / Reactor hops.
3. **Implementation:** Used pervasively across the suite: [`ElasticBankingDocument`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/ElasticBankingDocument.java), [`SearchResponse`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java), [`CircuitBreakerSnapshot`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/resilience/BankingCircuitBreakerService.java), and controller DTOs.
4. **Failure scenario:** Passing a mutable `List` or `Map` into a record allows callers to mutate the internal collection unless defensively copied (`List.copyOf(...)`) in a compact constructor; also **never** make JPA `@Entity` a `record` (Hibernate requires mutable no-arg constructors/proxies).
5. **Trade-off:** Concise value semantics & Jackson native support vs. lack of inheritance/mutability when rich JPA lifecycle proxies are required.

#### 84. Can a record extend another class? Can it implement interfaces? Explain the restrictions.
1. **Concept:** A Java `record` **cannot** extend any class (it implicitly extends `java.lang.Record` and is implicitly `final`, so it cannot be `abstract` or extended), **but can** implement multiple interfaces (including `sealed` interfaces!) and define static/instance methods.
2. **Architecture:** Combine `sealed interface BankingCommand permits OnboardCmd, PayCmd` with immutable `record OnboardCmd(...) implements BankingCommand` for algebraic command dispatch.
3. **Implementation:** Domain events & GraphQL payloads across POC 1–6 implement shared interfaces/projections cleanly while extending nothing.
4. **Failure scenario:** Trying to put shared mutable fields in an `abstract BaseDto` and extend it from a `record` fails compilation—composition or default interface methods should be used instead.
5. **Trade-off:** Prohibiting inheritance preserves value-equality contracts (`equals`/`hashCode` transparency) without Liskov substitution symmetry bugs.

#### 85. How would you use records as DTOs in Spring Boot REST APIs? What are the implications for validation and serialization?
1. **Concept:** Annotate compact record components directly with Jakarta Bean Validation (`@NotBlank`, `@Email`) for `@RequestBody` binding and Jackson 2.12+/3.x native canonical-constructor serialization without setters or default constructors.
2. **Architecture:** Controller receives `record OnboardRequest(@NotBlank String fullName, ...)` -> Jackson invokes canonical constructor -> `@Valid` validates parameters/fields -> response serializes immutable `record` cleanly.
3. **Implementation:** [`AccountController.OnboardRequest`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java) and [`SearchResponse`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java) use record DTOs across all POCs.
4. **Failure scenario:** Older annotation processors (outdated MapStruct/Jackson libraries) or Hibernate `@Entity` scanning fail on no-setter records, and defensive validation errors map onto constructor parameter names (`arg0`) unless `-parameters` compiler flag is enabled (`spring-boot-starter-parent` sets `-parameters`!).
5. **Trade-off:** Record DTOs eliminate Lombok boilerplate and guarantee uncorrupted request/response payloads vs. mutable builder DTOs needed when partial PATCH mutation fields are omitted.

#### 86. What is the difference between a record and a traditional Java class with getters, setters, constructors and `equals()`?
1. **Concept:** Records enforce **header-defined canonical state**, shallow immutability, no subclassing, and reflection/serialization guarantees (`ObjectInputStream` runs canonical constructor preventing gadget bypasses!), whereas traditional classes permit encapsulation hiding, mutable state, inheritance, and lazy invariants.
2. **Architecture:** Use **Records** at API, messaging, config, and event boundaries; use **Classes** for stateful services, JPA `@Entity` objects (`BankAccountEntity`, `PaymentEntity`), caches, and framework proxies.
3. **Implementation:** Separate JPA entities (`AccountDomain` classes) cleanly from immutable API/event records (`AccountStreamEvent`, `ElasticBankingDocument`) across POC 1–6.
4. **Failure scenario:** Using setters everywhere leads to partially initialized invalid states across concurrent threads and broken `HashSet` behavior if fields mutate after insertion.
5. **Trade-off:** Separating data carriers (`record`) from behavior/persistence classes aligns cleanly with functional core / imperative shell architecture.

#### 87. Explain text blocks introduced in Java 15 and available in Java 17. How do they simplify SQL, JSON and multiline strings?
1. **Concept:** Text blocks (`""" ... """`) automatically strip incidental leading indentation relative to the closing delimiter line, preserve newlines, and support `%s` `.formatted(...)` without `\n` or `\"` escaping clutter.
2. **Architecture:** Improves readability & zero-escape accuracy in JPA `@Query` native SQL, Elasticsearch DSL queries, GraphQL test payloads, and Camel/JSON templates.
3. **Implementation:** Used in SQL/DSL/JSON queries and integration tests across the suite (including Elasticsearch DSL formatting and GraphQL queries in POC tests).
4. **Failure scenario:** Misaligning the closing `"""` shifts indentation unexpectedly across formatted outputs, or interpolating untrusted user text directly into a SQL/JSON text block creates injection vulnerabilities (always bind parameters!).
5. **Trade-off:** Clean compile-time literal readability with zero runtime allocation penalty vs. concatenated string noise.

#### 88. What is the difference between `var` and explicit types? Where can `var` be used and where is it prohibited?
1. **Concept:** `var` (JDK 10+) performs **compile-time local variable type inference** (strongly statically typed—identical bytecode to explicit type, *not* dynamic JS typing). Allowed **only** on initialized local variables, enhanced `for` / try-with-resources variables, and lambda parameters (JDK 11); **prohibited** on fields, method signatures, return types, uninitialized vars, or `null` initializers.
2. **Architecture:** Reduces generic boilerplate inside implementations (`var ledgerMap = new ConcurrentHashMap<String, BigDecimal>();`) while keeping public API contracts explicitly typed.
3. **Implementation:** Applied cleanly in test suites (`var response = fallbackController.fallback("poc2").block();` in [`BankingGatewayTest`](shared-platform/api-gateway/src/test/java/com/banking/platform/gateway/BankingGatewayTest.java)) while public service APIs retain explicit contracts.
4. **Failure scenario:** Writing `var result = processData();` obscures non-obvious return types (`Mono` vs entity vs `Optional`) during code reviews, or `var list = new ArrayList<>();` infers `ArrayList<Object>`.
5. **Trade-off:** Judicious `var` on obvious RHS constructors improves signal-to-noise vs. overusing `var` on unclear factory chains which hurts maintainability.

#### 89. Explain the strong encapsulation changes introduced by JEP 403. How can they affect reflection-based frameworks?
1. **Concept:** JEP 403 (Java 17) strongly encapsulated JDK internal APIs (`sun.misc.*`, private `java.base` fields) by default—removing `--illegal-access=permit` so `setAccessible(true)` throws `InaccessibleObjectException` unless explicitly granted via `--add-opens`.
2. **Architecture:** Upgrade legacy Spring, Kryo, CGLIB, ByteBuddy, Mockito, and Gradle/Maven plugins compiled targeting Java 8 internals so they run cleanly on JDK 17/21 without breaking module boundaries.
3. **Implementation:** Suite runs cleanly on **JDK 21** + Spring Boot 4.2 + Mockito/ByteBuddy (`build.ps1`), strictly avoiding JDK internal reflection hacks (`sun.misc.Unsafe` replaced by `VarHandle` / `MethodHandles`).
4. **Failure scenario:** Legacy third-party serialization libraries reflecting into `java.lang.String.value` or `java.nio.DirectByteBuffer` crash at runtime with `InaccessibleObjectException` on JDK 17/21 upgrade unless `--add-opens` is configured temporarily or the library is upgraded.
5. **Trade-off:** Strong encapsulation hardens JVM security and eliminates brittle reliance on undocumented JDK internals vs. effortless legacy reflection hacks.

#### 90. What happened to the Security Manager in later Java versions? Explain the significance of its deprecation and removal.
1. **Concept:** `java.lang.SecurityManager` and Policy APIs were **deprecated for removal in Java 17 (JEP 411)** and **permanently disabled/removed in Java 24 (JEP 486)** due to high maintenance cost, brittle `doPrivileged` permission checks, and negligible real-world adoption in server apps.
2. **Architecture:** Replace in-JVM SecurityManager sandboxes with **OS/Container isolation** (non-root Docker UID, Kubernetes Pod Security Standards, Seccomp/AppArmor), **Java Module encapsulation**, and **Spring Security / RBAC / OAuth2**.
3. **Implementation:** Security boundaries in this suite rely strictly on container isolation + Spring Security RS256 RBAC ([`jwt-security`](shared-platform/security/jwt-security)) and Kubernetes NetworkPolicies—never deprecated `SecurityManager`.
4. **Failure scenario:** Legacy RMI/applet/framework code calling `System.setSecurityManager(...)` throws `UnsupportedOperationException` on Java 21+ unless `-Djava.security.manager=allow` temporary flag is set while migrating off it.
5. **Trade-off:** OS-container + network zero-trust sandboxing provides vastly stronger, faster isolation than coarse in-JVM SecurityManager checks.

---

### B. Java 21 Language Features

#### 91. Explain virtual threads introduced as a final feature in Java 21. How are they different from platform threads?
1. **Concept:** Virtual threads (Project Loom, JEP 444) are lightweight user-mode JVM-managed threads multiplexed (M:N) onto a small ForkJoinPool of OS **carrier platform threads**; when a virtual thread hits blocking JDK I/O (socket, lock, sleep), the JVM **unmounts** its stack chunk onto the heap freeing the carrier thread immediately.
2. **Architecture:** Traditional 1:1 platform threads cap at ~200–1,000 (~1MB native stack each + costly kernel context switches); Virtual Threads scale cleanly to **hundreds of thousands** of concurrent blocking request tasks with ~KB heap footprint.
3. **Implementation:** Enabled via `spring.threads.virtual.enabled=true` and `Executors.newVirtualThreadPerTaskExecutor()` across blocking MVC/Camel/JPA services (`poc-1`–`poc-6`), visible in logs (`ThreadType: VIRTUAL`).
4. **Failure scenario:** Pooling virtual threads in a fixed `ExecutorService` (`newFixedThreadPool(10)`) defeats their lightweight per-task design, or doing CPU-heavy crypto tight loops without blocking yields zero concurrency gain over core count.
5. **Trade-off:** Virtual threads let clean imperative blocking Spring MVC/JDBC code match reactive throughput on I/O workloads vs. WebFlux/Netty which still wins on fine-grained streaming backpressure (`Flux` / `Sinks.Many`).

#### 92. How would you migrate a Spring Boot blocking application to virtual threads? What application-level bottlenecks would remain?
1. **Concept:** Upgrade to Java 21 + Spring Boot 3.2+ (`spring.threads.virtual.enabled=true`), replace legacy `Executors.newFixedThreadPool` with `newVirtualThreadPerTaskExecutor()`, and audit dependencies to replace `synchronized` around I/O with `ReentrantLock`.
2. **Architecture:** Tomcat/Jetty spawns a fresh virtual thread per HTTP request -> Kafka/Camel/Async tasks run on virtual threads -> **external bottlenecks remain**: HikariCP DB pool caps, PostgreSQL CPU/connections, downstream API rate limits, and heap memory for large concurrent payloads.
3. **Implementation:** Set `spring.threads.virtual.enabled=true` across POCs 1–4, 5, 6 (while keeping WebFlux non-blocking in `api-gateway` and `poc5-fraud-reactive-stream`).
4. **Failure scenario:** Assuming virtual threads magically let a 20-connection DB pool run 10,000 queries causes massive `HikariPool` timeout queues; `synchronized` blocks inside older JDBC drivers pin carrier threads under contention (fixed in Java 24 JEP 491, critical on Java 21!).
5. **Trade-off:** Virtual threads turn OS thread exhaustion into explicit downstream capacity planning—requiring **Semaphores / Bulkheads** to bound concurrency toward finite DB/HTTP resources.

#### 93. Does using one million virtual threads mean your application can execute one million database queries simultaneously? Explain.
1. **Concept:** **No.** Virtual threads solve **JVM thread-per-request scheduling overhead**, not database CPU, disk IOPS, network sockets, lock contention, or HikariCP connection pool limits.
2. **Architecture:** 1M virtual threads calling `DataSource.getConnection()` immediately queue onto e.g. `100` Hikari connections (via `Semaphore` / Bulkhead / Hikari wait queue) and exceed PostgreSQL connection memory if unbounded.
3. **Implementation:** Bound concurrent DB/external work with **Resilience4j Bulkheads**, **Semaphore** permits, **Hikari `maximum-pool-size` + fast `connection-timeout`**, and **Kafka async batching**.
4. **Failure scenario:** Letting 100k virtual threads hold 10MB request buffers simultaneously waiting on a tiny DB pool triggers `OutOfMemoryError: Java heap space` before a single SQL timeout fires.
5. **Trade-off:** Always gate downstream scarce resources with Semaphores/Bulkheads rather than relying on thread-pool size limits that previously acted as accidental rate limiters!


#### 94. What is thread pinning in virtual threads? Under what circumstances can it affect scalability?
1. **Concept:** On Java 21, a virtual thread is **pinned** to its carrier OS thread (unable to unmount cleanly during blocking I/O) if it blocks inside a **`synchronized` block/method** or a **native JNI/foreign frame**.
2. **Architecture:** Carrier ForkJoinPool defaults to CPU cores (e.g., 8 carriers). If 8 virtual threads simultaneously block on slow DB/HTTP I/O while holding a `synchronized` monitor, all 8 OS carrier threads freeze stalling every other virtual thread on the node.
3. **Implementation:** Replace `synchronized` around I/O or lock contention with **`ReentrantLock`** (`lock()`/`unlock()` in `try/finally`), upgrade JDBC drivers/pools (`HikariCP`, Postgres driver), and profile with JFR `jdk.VirtualThreadPinned` / `-Djdk.tracePinnedThreads=full`.
4. **Failure scenario:** Legacy logging appenders (`Log4j`/`Logback` older versions) or legacy JDBC drivers running `synchronized` socket reads pin carriers cleanly into a total service stall under load spikes.
5. **Trade-off:** `ReentrantLock` adds a few lines of `try/finally` discipline while keeping virtual-thread unmounting 100% cooperative on Java 21 (noting JDK 24 JEP 491 later fixes monitor pinning in JVM).

#### 95. Explain structured concurrency in Java 21. What problem does it attempt to solve?
1. **Concept:** Structured Concurrency (`StructuredTaskScope` — Preview in JDK 21 JEP 453) binds the **lifetime of concurrent subtasks strictly to the lexical `try-with-resources` scope** that spawned them, guaranteeing automatic cancellation, error propagation, and zero leaked orphan threads.
2. **Architecture:** Unstructured `ExecutorService.submit()` can leave subtask B running orphaned consuming DB/HTTP resources after subtask A already failed; `StructuredTaskScope.ShutdownOnFailure` cancels siblings instantly on first failure and `join().throwIfFailed()` aggregates cleanly.
3. **Implementation:** Implemented `evaluateWithStructuredConcurrency(tenantId)` using `StructuredTaskScope.ShutdownOnFailure` + `--enable-preview` in [`Java21LanguageLab`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/Java21LanguageLab.java), tested in [`Java21AndConcurrencyTest`](java-spring-lab/java21-concurrency/src/test/java/com/banking/lab/concurrency/Java21AndConcurrencyTest.java).
4. **Failure scenario:** Forgetting to cancel sibling futures when one fails under `ExecutorService` creates zombie threads leaking sockets and polluting logs long after HTTP request aborted.
5. **Trade-off:** `StructuredTaskScope` simplifies observability (nested JFR/thread dumps) and cancellation safety dramatically vs. manual future bookkeeping, though preview API in Java 21 requires `--enable-preview` until finalized.

#### 96. What are scoped values in Java 21? How do they differ from ThreadLocal?
1. **Concept:** `ScopedValue<T>` (Preview in JDK 21 JEP 446) binds **immutable** per-execution context data (`ScopedValue.where(CURRENT_TENANT, id).run(...)`) restricted strictly to a bounded dynamic scope—eliminating `ThreadLocal`'s mutability, unbounded memory leaks, and expensive inheritance copy across millions of virtual threads.
2. **Architecture:** Request enters Filter -> binds `ScopedValue` for authenticated `UserContext` / `TraceId` -> automatically visible to child tasks inside `StructuredTaskScope` -> automatically unbound when `run`/`call` exits!
3. **Implementation:** Implemented `TENANT_CONTEXT` (`ScopedValue.newInstance()`) bound via `ScopedValue.where(TENANT_CONTEXT, tenantId).call(...)` across `StructuredTaskScope` subtasks in [`Java21LanguageLab`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/Java21LanguageLab.java).
4. **Failure scenario:** Creating `InheritableThreadLocal` across 100,000 virtual threads clones parent ThreadLocal maps per thread causing massive GC churn and forgotten `.remove()` leaks.
5. **Trade-off:** `ScopedValue` gives safe O(1) immutable sharing & zero leaks across virtual threads vs. mutable long-lived pooled `ThreadLocal` caches (`SimpleDateFormat` etc.).

#### 97. Explain record patterns introduced in Java 21. How can they simplify data deconstruction?
1. **Concept:** Record Patterns (JEP 440, finalized in Java 21) allow nesting deconstruction inside `instanceof` and `switch` (`case Transaction(Account(var id, _), BigDecimal amt) when amt.signum() > 0 -> ...`), extracting components declaratively in one step.
2. **Architecture:** Cleans up Saga event dispatchers, fraud rule evaluators, and GraphQL/Kafka union payload handlers by matching exact nested shapes without getter chains.
3. **Implementation:** Deconstruct immutable domain `record` DTOs cleanly in Fraud rule checks (`poc-5`) and Kafka event switches.
4. **Failure scenario:** Deeply nested patterns without type guards can panic `MatchException` if sealed hierarchies aren't respected or nested null components are matched carelessly (`case Box(String s)` throws NPE? No—it simply fails to match `null` component!).
5. **Trade-off:** Record patterns make structural matching concise and compiler-checked vs. brittle chained `instanceof` + `getFoo().getBar()` imperatives.

#### 98. What is pattern matching for switch in Java 21? Explain type patterns, null handling and exhaustive matching.
1. **Concept:** Java 21 `switch` (JEP 441) matches any type/record/guarded `when` clause (`case String s when !s.isBlank()`), handles `case null` explicitly (instead of throwing NPE implicitly), and enforces compile-time **exhaustiveness** over `sealed` types & enums.
2. **Architecture:** Replaces sprawling `if/else if` chains in API Exception mappers, Payment state machines (`PENDING -> SETTLED -> COMPENSATED`), and fraud tier classifiers.
3. **Implementation:** Combine `sealed interface` events with `switch (event) { case null -> ...; case PaymentApproved p -> ...; case PaymentRejected r when r.fraudScore() > 80 -> ...; }`.
4. **Failure scenario:** Adding a wildcard `default:` branch on a `sealed` switch disables the compiler warning when a future developer adds a new `sealed` subclass, silently falling into `default` bugs!
5. **Trade-off:** Guarded exhaustive `switch` removes bug-prone `default` catch-alls and null checks while keeping branch order strictly checked (most specific before guarded/parent).

#### 99. What are sequenced collections introduced in Java 21? Explain `SequencedCollection`, `SequencedSet` and `SequencedMap`.
1. **Concept:** JEP 431 added unified encounter-order interfaces—`SequencedCollection<E>`, `SequencedSet<E>`, and `SequencedMap<K, V>`—inserted cleanly above `List`, `Deque`, `LinkedHashSet`, `SortedSet`, `LinkedHashMap`, and `SortedMap`.
2. **Architecture:** Eliminates inconsistent APIs (`list.get(list.size()-1)` vs `deque.getLast()` vs `set.iterator().next()`) when processing ordered ledger audit trails, LRU fraud windows, or sorted payment batches.
3. **Implementation:** Provides uniform `getFirst()`, `getLast()`, `addFirst()`, `addLast()`, `removeFirst()`, `removeLast()`, `reversed()`, plus `firstEntry()`/`lastEntry()`/`putFirst()` on `SequencedMap`.
4. **Failure scenario:** Calling `addFirst()` on an immutable `List.of()` or naturally sorted `TreeSet` throws `UnsupportedOperationException` at runtime because order is fixed or comparator-driven.
5. **Trade-off:** Unified encounter-order views (`reversed()` returns zero-copy reverse view!) simplify collection helpers without allocating intermediate reversed copies.

#### 100. How would you use `getFirst()`, `getLast()`, `addFirst()` and `reversed()` in a Java 21 application?
1. **Concept:** Use `list.getLast()` to fetch the newest ledger/Saga step, `reversed()` to iterate recent fraud alerts newest-first without cloning, and `linkedMap.putFirst()`/`lastEntry()` in ordered LRU/audit structures.
2. **Architecture:** In `SagaOrchestrator` audit inspection or `poc-5` rolling tx window: `steps.getLast()` reads final outcome cleanly and `for (var step : steps.reversed())` walks compensations cleanly in reverse order!
3. **Implementation:** Replace verbose `list.get(list.size() - 1)` across Java 21 services and cleanly handle `NoSuchElementException` on empty sequenced collections (`steps.isEmpty()` check first).
4. **Failure scenario:** Mutating the underlying list while iterating `list.reversed()` still throws `ConcurrentModificationException`, and `getLast()` on an empty list throws `NoSuchElementException` (unlike `Deque.peekLast()`).
5. **Trade-off:** Zero-copy `reversed()` O(1) view avoids O(N) `Collections.reverse(new ArrayList<>(...))` heap copies while keeping iteration semantics crisp.

---

### C. Concurrency and Multithreading

#### 101. Explain the difference between `synchronized`, `ReentrantLock` and `ReadWriteLock`.
1. **Concept:** `synchronized` is JVM intrinsic monitor locking (auto-released, non-interruptible, no timeout, **pins Java 21 virtual threads**); `ReentrantLock` offers explicit `tryLock(timeout)`, `lockInterruptibly()`, fairness flag, multiple `Condition`s, and **virtual-thread friendly** unmounting; `ReadWriteLock` (`ReentrantReadWriteLock` / `StampedLock`) lets multiple readers proceed concurrently while serializing exclusive writers.
2. **Architecture:** Use `ReentrantLock` around critical balance mutations or Java 21 I/O sections; use `ReadWriteLock`/`StampedLock` on read-heavy mostly-static caches (currency FX rates / routing tables).
3. **Implementation:** Pair per-account DB optimistic `@Version` locking in POC 1/2 with `ReentrantLock` (never `synchronized` around external I/O) for in-JVM critical guards.
4. **Failure scenario:** Forgetting `lock.unlock()` inside a `finally` block on exception permanently deadlocks every subsequent thread requesting that `ReentrantLock`.
5. **Trade-off:** `ReentrantLock` costs explicit `try/finally` boilerplate in exchange for deadlock-free `tryLock(timeout)` and zero Java 21 carrier thread pinning.

#### 102. What is the Java Memory Model? Explain happens-before relationships with practical examples.
1. **Concept:** JMM defines visibility, atomicity, and ordering rules across CPU caches and JIT reorderings via **happens-before** (`A hb B` guarantees writes by A are visible to B): **program order**, **monitor lock/unlock**, **`volatile` write/read**, **thread start/join**, and **`final` field safe publication**.
2. **Architecture:** Without happens-before, Thread B reading a shared non-volatile `boolean initialized` or partially constructed mutable config may spin forever in a cached register or observe zeroed fields.
3. **Implementation:** Publish immutable `record` configs safely via `volatile` or `AtomicReference`, or mutate shared state inside `ConcurrentHashMap` / `ReentrantLock` boundaries (`BankingElasticSearchService` local mirror).
4. **Failure scenario:** Broken Double-Checked Locking (`if (instance == null) synchronized { if (instance == null) instance = new Svc(); }`) without **`volatile instance`** allows JIT to publish a partially initialized reference to another thread.
5. **Trade-off:** Lean on higher-level JUC primitives (`ConcurrentHashMap`, `CompletableFuture`, immutable `record`) rather than hand-rolling subtle lock-free `volatile` protocols.

#### 103. What is the difference between `volatile` and `AtomicInteger`? Can volatile alone make increment operations thread-safe?
1. **Concept:** `volatile` guarantees cross-thread **visibility** and prevents instruction reordering, **NOT atomicity**; `count++` is 3 separate CPU steps (**read -> increment -> write**), so two threads lose updates under `volatile int`! `AtomicInteger` pairs `volatile` memory with hardware **CAS (`compareAndSet`)** instructions making increments atomic.
2. **Architecture:** Use `volatile` strictly for single-writer status flags (`volatile boolean shutdownRequested`) or immutable config pointer swaps; use `AtomicInteger`/`LongAdder` for concurrent counters/metrics.
3. **Implementation:** High-contention counters (fraud TPS telemetry) use `LongAdder` (striped cells reducing CAS spinning) rather than `AtomicInteger`.
4. **Failure scenario:** Tracking idempotency sequence counters or daily transaction counts with `volatile int` silently drops increments under parallel load spikes.
5. **Trade-off:** `LongAdder` dramatically outperforms `AtomicLong` under heavy multi-core increment contention while trading exact point-in-time snapshot speed.

#### 104. Explain CAS (Compare-And-Swap). How do atomic classes use it?
1. **Concept:** CAS is an atomic CPU instruction (`LOCK CMPXCHG` on x86) checking `if (*addr == expected) { *addr = updated; return true; } else return false;`; `Atomic*` classes loop (`compareAndSet`) lock-free using `VarHandle`/`Unsafe` until swap succeeds.
2. **Architecture:** Enables non-blocking thread safety in `ConcurrentHashMap` buckets, `AtomicReference`, `LongAdder`, and `Sinks.Many` lock-free producers (`ReactiveAccountKycService`) without OS mutex context switches.
3. **Implementation:** `ConcurrentHashMap.compute()` / `AtomicReference.updateAndGet()` updates shared circuit states and caches cleanly without blocking threads.
4. **Failure scenario:** Under extreme contention on one hot variable, CAS retry loops burn 100% CPU ("CAS storm"); also **ABA problem** (value changes `A -> B -> A` unnoticed) is solved via `AtomicStampedReference` when identity/version matters.
5. **Trade-off:** Lock-free CAS shines under low-to-moderate contention avoiding thread suspension, whereas `ReentrantLock`/sharded `LongAdder` beats hot CAS spinning under extreme write contention.

#### 105. What is the difference between `CompletableFuture`, `Future` and `ExecutorService`?
1. **Concept:** `ExecutorService` manages task submission/thread lifecycle; `Future` is a blocking pull handle (`.get()` blocks, cannot chain callbacks or compose non-blockingly); `CompletableFuture` implements both `Future` and **`CompletionStage`**, enabling non-blocking fluent pipelines (`.thenApply`, `.thenCompose`, `.thenCombine`, `.exceptionally`) and manual completion.
2. **Architecture:** Fan out concurrent service calls in imperative/Java services (`poc-3` integration adapters, Saga pre-checks) on dedicated pools (`CompletableFuture.supplyAsync(..., virtualExecutor)`) without blocking caller threads until final join.
3. **Implementation:** Combine independent calls via `CompletableFuture.allOf` / `thenCombine`, specifying explicit `Executor` (never leaving slow blocking I/O on shared `ForkJoinPool.commonPool()`).
4. **Failure scenario:** Calling `CompletableFuture.supplyAsync(() -> blockingHttp())` without a custom `Executor` hijacks `ForkJoinPool.commonPool()` (size `cores - 1`), starving parallel streams and other async tasks JVM-wide!
5. **Trade-off:** `CompletableFuture` + Java 21 `newVirtualThreadPerTaskExecutor()` excels at finite async DAG fan-outs, whereas Project Reactor (`Mono`/`Flux`) excels when streaming & backpressure are required.

#### 106. How would you execute three independent API calls concurrently using `CompletableFuture` and combine their results?
1. **Concept:** Launch all three via `CompletableFuture.supplyAsync(task, customExecutor)` with `.orTimeout(2, SECONDS).exceptionally(fallback)` per leg, join via `CompletableFuture.allOf(f1, f2, f3)`, and map typed `.join()` results.
2. **Architecture:** Customer + Credit Score + KYC run in parallel on bounded/virtual executor -> total latency = `max(T1, T2, T3)` instead of `T1 + T2 + T3` -> combine into unified `DashboardResponse` record.
3. **Implementation:** Use `thenCombine` for pairs or `allOf(f1, f2, f3).thenApply(v -> new Result(f1.join(), f2.join(), f3.join()))` with explicit executor (`Executors.newVirtualThreadPerTaskExecutor()`).
4. **Failure scenario:** Passing blocking calls to default `commonPool`, omitting `.orTimeout()` (hanging forever on dead socket), or letting one leg throw inside `allOf` without cancelling the remaining 2 legs wastes downstream capacity.
5. **Trade-off:** `CompletableFuture` gives crisp JDK-native fan-out vs. `Mono.zip` ([`ReactiveOperatorsSupport`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java)) which adds built-in lazy subscription cancellation when any branch errors.


#### 107. What happens if an exception occurs inside a `CompletableFuture` chain? Explain `exceptionally()`, `handle()` and `whenComplete()`.
1. **Concept:** Exceptions wrap in `CompletionException` and short-circuit downstream `thenApply`/`thenCompose` stages until caught: **`exceptionally(fn)`** runs only on error to return a fallback value; **`handle((res, ex) -> ...)`** always runs to transform either outcome or error into a new value; **`whenComplete((res, ex) -> ...)`** inspects result/exception side-effects (logging/metrics) without altering or recovering the outcome.
2. **Architecture:** Downstream RPC fails -> `whenComplete` logs OTel failure metric -> `exceptionally` returns `FALLBACK_SCORE` (or `handle` wraps Result/Error union) -> pipeline continues gracefully.
3. **Implementation:** Use `handle((val, ex) -> ex != null ? fallback(ex) : val)` for resilient aggregation, remembering to unwrap `ex instanceof CompletionException ce ? ce.getCause() : ex`.
4. **Failure scenario:** Mistakenly assuming `whenComplete` catches/recovers an exception leaves the returned `CompletableFuture` still completed exceptionally, crashing `.join()`.
5. **Trade-off:** Using `exceptionally` + `whenComplete` cleanly separates side-effect observability from fallback recovery.

#### 108. Explain ForkJoinPool and work stealing. What types of workloads benefit from it?
1. **Concept:** `ForkJoinPool` runs recursive divide-and-conquer `ForkJoinTask`s across per-worker double-ended queues (`Deque`): each worker pushes/pops LIFO from its own head (hot CPU cache locality) while idle workers **steal FIFO from the tail** of busy workers' queues, minimizing contention.
2. **Architecture:** Optimized strictly for **CPU-bound** parallel computation (large data sorting/risk scoring matrices) and serves as the carrier scheduler for **Java 21 Virtual Threads** in FIFO mode.
3. **Implementation:** Never submit blocking JDBC/REST calls onto `ForkJoinPool.commonPool()`; keep commonPool strictly non-blocking or use `ManagedBlocker` / Java 21 virtual threads.
4. **Failure scenario:** Running 50 blocking DB queries inside `parallelStream()` locks up `ForkJoinPool.commonPool()` globally, stalling every other parallel task across unrelated Spring beans.
5. **Trade-off:** Work-stealing maximizes multi-core CPU cache utilization for compute splits vs. `VirtualThread` carrier scheduling specifically tuned for blocking I/O.

#### 109. How can ThreadLocal cause memory leaks in thread pools? How would you prevent them?
1. **Concept:** Worker threads in Tomcat/Hikari/Executor pools **never die**, holding a `ThreadLocalMap` whose entries have `WeakReference` keys (`ThreadLocal` instance) but **strong `Object` values**; if the key is GC'd or reused without calling `.remove()`, the strong value leaks memory permanently *and* leaks User A's security context onto User B's next request!
2. **Architecture:** Filter sets `CorrelationContext` / `TenantContext` at request entry -> MUST execute `Context.clear()` inside a **`try { chain.doFilter(...); } finally { Context.clear(); }`**.
3. **Implementation:** Prefer Java 21 **`ScopedValue`** (automatically unbound after scope exit) or Spring `OncePerRequestFilter` `finally` cleanup (`MDC.clear()` / `SecurityContextHolder.clearContext()`).
4. **Failure scenario:** Request #1 throws an early validation error skipping post-controller cleanup; Thread-42 processes Request #2 holding Request #1's tenant ID or `byte[]` buffer forever.
5. **Trade-off:** `ScopedValue` / strict `try-finally` filter cleanup completely eliminates pool leaks vs. ad-hoc controller cleanup.

#### 110. How would you diagnose deadlocks, race conditions and thread starvation in a production Java application?
1. **Concept:** Capture non-destructive diagnostics immediately before restarting pods: **`jcmd <pid> Thread.print`** (deadlock cycle detection + stack states), **Java Flight Recorder (`jcmd <pid> JFR.start`)**, **`jcmd Thread.dump_to_file -format=json`** (JDK 21 virtual thread tree!), and Micrometer/Tempo wait metrics.
2. **Architecture:** Deadlocks show exact mutual lock ownership cycles at bottom of `Thread.print`; Starvation shows all workers stuck `WAITING` on one pool (`HikariPool` / `synchronized` pin); Race conditions surface via stress replay, JFR lock contention events, & deterministic audit logs.
3. **Implementation:** Enable continuous low-overhead JFR (<1% CPU), `-XX:+HeapDumpOnOutOfMemoryError`, and monitor Prometheus thread/Hikari/CB metrics via Grafana.
4. **Failure scenario:** Auto-scaling restarts crashed pods immediately discarding volatile thread dumps, turning transient production deadlocks into unsolvable recurring P1s.
5. **Trade-off:** Continuous JFR + automated pre-restart diagnostic capture preserves forensic root evidence safely with <1% overhead.

---

### D. JVM, Memory and Performance

#### 111. Explain the JVM memory structure, including heap, stack, metaspace and program counter register.
1. **Concept:** **Heap** (shared across threads; Young Eden/Survivor + Old Gen holding all objects & arrays), **Thread Stacks** (per-thread private frames for local primitives, references, operand stack—can throw `StackOverflowError`), **Metaspace** (native OS memory storing loaded class metadata/bytecode, bounded via `-XX:MaxMetaspaceSize`), **Code Cache** (JIT native machine code), and **PC Register** (per-thread current bytecode instruction pointer).
2. **Architecture:** Microservice container sizing sets `-XX:MaxRAMPercentage=75.0` leaving ~25% native headroom for Metaspace, DirectByteBuffers (Netty/Kafka!), thread stacks, and OS overhead.
3. **Implementation:** Docker/Helm JVM opts size Heap proportionally while bounding Metaspace & Netty direct buffers (`io.netty.maxDirectMemory`) inside Kubernetes memory limits.
4. **Failure scenario:** Setting `-Xmx` equal to 100% of container K8s memory limit leaves zero room for Netty DirectByteBuffers & Metaspace, getting pods killed silently by Linux **OOMKiller (Exit 137)** without a Java heap dump!
5. **Trade-off:** Proper native + heap budgeting (`70–75% MaxRAMPercentage`) prevents silent container OOMKills while maximizing object allocation throughput.

#### 112. Explain G1 Garbage Collector. How does it differ from older garbage collection approaches?
1. **Concept:** **G1 GC** (default in Java 17 & 21) splits the heap into ~2,048 small equal-sized **Regions** (Eden/Survivor/Old/Humongous) instead of contiguous fixed generations, tracking cross-region Remembered Sets (`RSet`) and prioritizing collecting regions with **most garbage first ("Garbage First")** to hit predictable pause-time targets (`-XX:MaxGCPauseMillis=200`).
2. **Architecture:** Replaces CMS/Parallel GC's full-heap compaction STW stalls with incremental region evacuations + concurrent marking phases suitable for general 4GB–64GB microservices.
3. **Implementation:** Standard GC across POC 1–6 containers; avoid allocations >50% of a G1 region size ("Humongous objects" like giant unchunked `byte[]` KYC buffers) which bypass Young Gen straight to Old Gen and cause fragmentation.
4. **Failure scenario:** Frequent >16MB `byte[]` file/JSON allocations trigger humongous-allocation fragmentation forcing sudden G1 Full GC STW pauses of multiple seconds.
5. **Trade-off:** G1 balances high throughput + low memory overhead + soft pause goals cleanly vs. ZGC's ultra-low sub-ms pauses that trade ~5–15% CPU/RAM overhead.

#### 113. What is ZGC? When might you consider it for a latency-sensitive application?
1. **Concept:** **ZGC** (and **Generational ZGC** in Java 21 via `-XX:+UseZGC -XX:+ZGenerational`) is a scalable low-latency collector doing marking, relocation, and reference remapping **concurrently with running app threads** via **colored pointers & load barriers**, keeping STW pauses **under 1 millisecond** even on multi-terabyte heaps.
2. **Architecture:** Best suited for ultra-low-latency p99.9 SLA services like real-time fraud scoring (`poc5-fraud-reactive-stream`), HFT payment switches, and API Gateway where a 150ms G1 pause violates SLA or trips timeouts.
3. **Implementation:** Enable `-XX:+UseZGC -XX:+ZGenerational` cleanly on Java 21 pods with ample CPU/heap headroom so concurrent GC threads outpace application allocation rate.
4. **Failure scenario:** Enabling ZGC inside an under-provisioned 1-vCPU container with tight heap causes **allocation stalls** because app threads allocate faster than ZGC's concurrent collector can reclaim.
5. **Trade-off:** Generational ZGC delivers deterministic <1ms pause times cleanly vs. slightly lower peak throughput and slightly higher CPU/RAM headroom compared to G1/Parallel GC.

#### 114. What is the difference between minor, major and full garbage collection?
1. **Concept:** **Minor GC** collects only Young Generation (Eden + Survivor—fast STW copying live survivors); **Major GC** collects Old Generation; **Full GC** stops all app threads to clean Young + Old + Metaspace + compact heap—the primary culprit behind production latency spikes.
2. **Architecture:** Healthy microservices experience frequent fast Minor GCs (<15ms) and occasional concurrent Old marking cycles, with **zero Full GCs**.
3. **Implementation:** Monitor `jvm_gc_pause_seconds_max` & `jvm_gc_live_data_size_bytes` in Prometheus/Grafana ([`infrastructure/prometheus`](infrastructure/prometheus)) alerting immediately on Full GC events.
4. **Failure scenario:** Holding growing static `HashMap` caches, unbounded `Sinks.Many` buffers, or session leaks pushes live Old Gen toward 100%, triggering back-to-back multi-second Full GCs ("GC thrashing") before finally throwing `OutOfMemoryError`.
5. **Trade-off:** Inspecting allocation rates & survivor aging via GC logs (`-Xlog:gc*`) prevents premature Old Gen promotion cleanly vs. blindly doubling `-Xmx`.

#### 115. How would you investigate an application experiencing frequent full garbage collections?
1. **Concept:** Inspect GC cause (`gc*` logs: Allocation Failure vs Humongous vs Metadata GC Threshold), capture a **Heap Dump (`jcmd GC.heap_dump` or `-XX:+HeapDumpOnOutOfMemoryError`)** + **JFR Allocation profile**, and analyze **Dominator Tree / GC Roots** in Eclipse MAT.
2. **Architecture:** Distinguish **memory leak** (Old Gen baseline climbs monotonically after each GC until full) vs **live working-set / undersized heap** vs **humongous arrays** vs **Metaspace leak** (dynamic proxy/classloader growth).
3. **Implementation:** Trace culprit retaining paths in MAT (e.g., unclosed cache, huge unbounded JPA `findAll()` query, un-capped reactor buffer), fix bounded caps/streaming pagination, then tune `-Xmx` & region size.
4. **Failure scenario:** Deleting/restarting the pod without capturing the heap dump or blindly inflating `-Xmx` from 2GB to 16GB merely delays the crash from 4 hours to 32 hours while worsening Full GC duration 8x.
5. **Trade-off:** Dominator-tree & JFR allocation profiling pinpoints exact leaking classes in minutes vs. expensive infrastructure vertical scaling.

#### 116. What is escape analysis? How can the JVM optimize object allocation?
1. **Concept:** JIT C2 **Escape Analysis** proves whether a newly allocated object remains confined strictly within a thread or method (`NoEscape` / `ArgEscape`), unlocking three major optimizations: **Scalar Replacement** (exploding object fields straight into CPU registers—zero heap allocation!), **Stack Allocation**, and **Lock Elision** (removing `synchronized` on non-escaping local objects).
2. **Architecture:** Small short-lived Java `record` DTOs, iterators, and lambda captures inside hot reactive pipelines often vanish completely at runtime into registers via scalar replacement.
3. **Implementation:** Keep hot-path methods compact (below JIT inlining thresholds) and avoid storing short-lived helper records into static/heap collections where they escape.
4. **Failure scenario:** Exceedingly huge methods prevent JIT inlining so objects appear to "escape" into callee frames, forcing actual heap allocation and raising Young GC pressure under 10k RPS.
5. **Trade-off:** Clean small methods + immutable local records leverage JIT Scalar Replacement naturally without ugly manual object pooling.

#### 117. Explain class loading, linking and initialization. What are the roles of bootstrap, platform and application class loaders?
1. **Concept:** JVM loads classes in three phases: **Loading** (finding binary `.class` bytes), **Linking** (*Verification* of bytecode safety, *Preparation* allocating static fields with default 0/`null`, *Resolution* of symbolic refs), and **Initialization** (running `<clinit>` static initializers on first active use).
2. **Architecture:** Delegation hierarchy (Java 9+): **Bootstrap** (`java.base`, native) <- **Platform** (`java.sql`, JDK modules) <- **Application/System** (app classpath & Spring jars), delegating parent-first so core `java.lang.String` cannot be spoofed.
3. **Implementation:** Spring Boot `LaunchedURLClassLoader` loads nested fat-JAR dependencies cleanly while Quarkus/Tomcat/OSGi or plugins may invert parent-first when isolating versions.
4. **Failure scenario:** Two conflicting versions of a library (`guava` / `jackson`) on classpath cause `NoSuchMethodError` or `ClassCastException` ("`Foo` loaded by `AppClassLoader` cannot be cast to `Foo` loaded by `CustomClassLoader`"); exceptions inside `static {}` throw `ExceptionInInitializerError` then `NoClassDefFoundError` later.
5. **Trade-off:** Maven BOM alignment (`spring-boot-dependencies` + explicit `<dependencyManagement>` in root `pom.xml`) eliminates classpath classloader conflicts cleanly.

#### 118. What is the difference between `MethodHandles`, reflection and direct method invocation?
1. **Concept:** **Direct call** (`obj.pay()`) links statically and JIT-inlines maximally; **Reflection (`java.lang.reflect.Method`)** validates access & boxes primitives (`Object[]`) dynamically on every call (slower, though JDK 18+ delegates via `MethodHandle` under the hood); **`MethodHandles` + `LambdaMetafactory`** validates access once at lookup time, avoids Object[] boxing with `invokeExact`, and enables JIT constant-folding/inlining near direct-call speed.
2. **Architecture:** Frameworks (Jackson, Spring Data, Hibernate, Camel) generate `MethodHandle`/`LambdaMetafactory` accessors at startup rather than reflecting per-row inside 100k RPS request loops.
3. **Implementation:** Prefer direct interfaces or startup-cached `MethodHandles.Lookup` / compiled lambdas over runtime `Class.forName` + `Method.invoke` in hot banking paths.
4. **Failure scenario:** Calling `getDeclaredMethod` inside a tight serialization loop allocates `Object[]`, triggers security/accessibility checks, and degrades throughput orders of magnitude.
5. **Trade-off:** `MethodHandles` achieves near-native JIT speed cleanly when dynamic dispatch is mandatory vs. reflection's simple ergonomics for rare startup-only configuration wiring.


#### 119. How can improper use of Java serialization create security vulnerabilities?
1. **Concept:** Classic `ObjectInputStream.readObject()` deserializes arbitrary untrusted byte streams instantiating classes and invoking `readObject()` **before type casting**, allowing attackers to chain **gadget chains** present on classpath into Remote Code Execution (RCE) or DoS.
2. **Architecture:** Never expose Java native binary serialization over HTTP, Redis, Kafka, or RMI; enforce JSON (`Jackson` without `enableDefaultTyping()`), **Protobuf/gRPC** (all 6 POCs!), and JEP 290 **`ObjectInputFilter`** if legacy Java serialization cannot yet be removed.
3. **Implementation:** All cross-service communication in this suite strictly uses **Protobuf/gRPC**, **GraphQL**, or typed **Jackson JSON records** (`kafka-common`, `poc-1`–`poc-6`), banning untrusted Java `Serializable` blobs.
4. **Failure scenario:** Enabling Jackson polymorphic `ObjectMapper.enableDefaultTyping()` or deserializing untrusted Redis/cookie bytes lets an attacker craft a Spring/Commons gadget payload executing OS shells (`Runtime.exec`).
5. **Trade-off:** Explicit schema-bound Protobuf/JSON DTOs eliminate gadget RCE surfaces completely while enabling cross-language clients (React + Java).

#### 120. How would you investigate high CPU usage, memory leaks and thread contention using JVM diagnostic tools?
1. **Concept:** Execute systematic live telemetry triage: **`top -H -p <pid>`** (map hot OS TID -> hex -> match `nid=0x...` in **`jcmd Thread.print`** for CPU hotspots), **JFR continuous recording (`CPU Execution` + `JavaMonitorEnter` + `ObjectAllocationInNewTLAB`)**, and **`jcmd GC.heap_dump`** / **`async-profiler` flamegraphs**.
2. **Architecture:** High CPU -> inspect runnable stacks in flamegraph (regex catastrophic backtracking, infinite loop, GC thrash); Contention -> inspect `BLOCKED` threads & JFR monitor wait time; Memory leak -> diff heap histograms (`jcmd GC.class_histogram`) over 15 min -> analyze dominator tree in MAT.
3. **Implementation:** Run Prometheus JVM metrics + Grafana dashboards (`jvm_cpu_usage`, `jvm_gc_pause`, `hikaricp`) alongside `jcmd` diagnostic scripts before terminating degraded K8s pods.
4. **Failure scenario:** Measuring CPU blindly without isolating GC threads (`GC Thread#0`) misdiagnoses a **memory leak causing 95% GC CPU thrashing** as a business logic CPU loop.
5. **Trade-off:** `async-profiler` + JFR provide <1% production-safe flamegraphs uncovering CPU, allocation, and lock bottlenecks simultaneously vs. heavy sampling profilers.

---

### E. Advanced Java Programming and Architecture

#### 121. Explain the difference between `HashMap`, `ConcurrentHashMap` and `Hashtable`.
1. **Concept:** **`Hashtable`** is legacy synchronized globally (locking the entire map per get/put—zero concurrency, forbids `null` keys/values); **`HashMap`** is unsynchronized fastest single-thread map (allows 1 `null` key, throws `ConcurrentModificationException` or corrupts cycles under concurrent writes); **`ConcurrentHashMap`** uses **per-bucket CAS + fine-grained head-node `synchronized`** writes with lock-free `volatile` reads (forbids `null` to prevent ambiguity between missing key and null value).
2. **Architecture:** Use `ConcurrentHashMap` for shared thread-safe in-memory state (`BankingElasticSearchService.localMirror`, Saga registries); use `HashMap` strictly locally inside single-thread methods.
3. **Implementation:** [`BankingElasticSearchService`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java) isolates per-index documents inside nested `ConcurrentHashMap<String, Map<String, ElasticBankingDocument>>` via atomic `computeIfAbsent`.
4. **Failure scenario:** Calling separate `if (!map.containsKey(k)) map.put(k, v)` on `ConcurrentHashMap` creates a check-then-act race condition—always use atomic **`computeIfAbsent(k, ...)`**. Also calling slow blocking I/O inside `computeIfAbsent` blocks other keys hashing to the same bucket!
5. **Trade-off:** `ConcurrentHashMap` scales nearly linearly across readers & disjoint writers vs. `Collections.synchronizedMap` global lock bottlenecks.

#### 122. How does `HashMap` work internally? Explain hashing, collisions, resizing and treeification.
1. **Concept:** `HashMap` hashes `key.hashCode()`, applies supplemental XOR spread `(h = key.hashCode()) ^ (h >>> 16)` to mix upper bits into `(n - 1) & h` bucket index; collisions chain in linked nodes until a bucket reaches **`TREEIFY_THRESHOLD = 8`** (and table capacity `>= MIN_TREEIFY_CAPACITY = 64`), converting the bucket to a **Red-Black Tree (`O(log n)`)** to defeat hash-collision DoS attacks, untreeifying below 6; exceeds `capacity * loadFactor (0.75)` -> doubles table cleanly (since power-of-2, nodes either stay at `idx` or shift to `idx + oldCap`).
2. **Architecture:** Presizes maps (`HashMap.newHashMap(expectedSize)` in Java 19+) in hot JSON/ledger aggregation loops to avoid repeated O(n) rehashing copies.
3. **Implementation:** Ensure domain keys (`AccountId`, `SagaKey` records) implement clean immutable `equals` + `hashCode` distributing uniformly across buckets.
4. **Failure scenario:** Failing to pre-size a 100,000-entry `HashMap` wastes multiple full array reallocations; poor constant `hashCode() { return 1; }` turns O(1) lookups into O(log n) tree ops (or O(n) pre-Java 8).
5. **Trade-off:** Java 8+ balanced tree buckets eliminate worst-case O(n) hash-flooding DoS cleanly while keeping normal empty/short buckets minimal memory footprint.

#### 123. What happens when mutable objects are used as keys in a HashMap?
1. **Concept:** Inserting an object computes its bucket from `hashCode()` at `put` time; mutating any field used by `hashCode`/`equals` later leaves the entry stranded in the **wrong bucket**, making `.get(key)`, `.containsKey(key)`, and `.remove(key)` fail permanently (`null` / `false`)—a silent **memory leak**!
2. **Architecture:** Strictly enforce **immutable keys**: `String`, `UUID`, `Long`, enums, or Java `record` keys composed solely of immutable components.
3. **Implementation:** Every `Map` / cache key in POC 1–6 uses immutable `String` IDs, `UUID`, or immutable Java `record` values.
4. **Failure scenario:** Using a JPA `@Entity` whose `id` is `null` before `persist()` and non-null after `persist()` (or whose fields mutate) inside a `HashSet`/`HashMap` corrupts equality lookups unpredictably.
5. **Trade-off:** Immutable `record`/`String` keys eliminate bucket-drift bugs entirely at zero extra runtime cost.

#### 124. Explain the Stream API's lazy evaluation and terminal operations. What happens when a stream has no terminal operation?
1. **Concept:** Intermediate Stream operations (`filter`, `map`, `flatMap`, `sorted`, `limit`) are **100% lazy**—they simply build a linked pipeline metadata descriptor and execute **zero elements** until a **terminal operation** (`collect`, `toList`, `reduce`, `findFirst`, `forEach`, `count`) triggers pull-based loop fusion and short-circuits on `limit`/`anyMatch`.
2. **Architecture:** Stream without a terminal operation returns an unused `Stream<T>` object—doing **zero work** and ignoring DB/network effects silently!
3. **Implementation:** Use Java 16+ concise `.toList()` unmodifiable collector and short-circuiting `.findFirst()` across ledger/risk pipelines.
4. **Failure scenario:** Developer writes `alerts.stream().map(this::sendAuditAlert);` forgetting `.forEach(...)` / `.toList()`—code compiles with zero warnings, tests pass superficially, and zero alerts ever send in production; reusing a consumed `Stream` throws `IllegalStateException`.
5. **Trade-off:** Lazy loop fusion avoids allocating intermediate lists between `filter -> map -> limit(5)` vs. eager step-by-step loops.

#### 125. What is the difference between `map()`, `flatMap()` and `mapMulti()`?
1. **Concept:** **`map()`** transforms `1 -> 1`; **`flatMap()`** transforms `1 -> Stream<R>` and flattens nested streams (`1 -> 0..N`), allocating a `Stream` wrapper per element; **`mapMulti((elem, consumer) -> ...)`** (Java 16+) uses imperative push (`consumer.accept(...)`) yielding `0..N` outputs **without allocating inner `Stream` objects** and works cleanly when replacing `filter+map` (`instanceof` casts).
2. **Architecture:** Use `mapMulti` on high-throughput hot streams filtering + flattening small conditional lists (`if (item instanceof CardTx ct) consumer.accept(ct)`) or deep recursive flattening.
3. **Implementation:** Combine `Stream.map` / `flatMap` / `mapMulti` cleanly on Java collections, mirroring Reactor's reactive `Flux.flatMap` / `flatMapMany` ([`ReactiveOperatorsSupport`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java)).
4. **Failure scenario:** Returning `Stream.empty()` inside `flatMap` millions of times per second allocates unnecessary Spliterator garbage vs. `mapMulti` emitting nothing cleanly.
5. **Trade-off:** `flatMap` stays cleaner when mapping an existing `Collection::stream`, whereas `mapMulti` avoids stream overhead for conditional 0/1/few imperative expansions.

#### 126. How do parallel streams work? Why can they reduce performance in some enterprise applications?
1. **Concept:** `parallelStream()` splits data using `Spliterator` (`trySplit()`) and executes chunks across the JVM-wide shared **`ForkJoinPool.commonPool()`** (`cores - 1` worker threads plus caller thread).
2. **Architecture:** Disastrous for enterprise I/O (`WebClient`, JDBC, file calls) because blocking commonPool threads starves all unrelated services on the JVM; also harms small collections (<10k trivial items) where fork/join splitting + boxing exceeds CPU compute work, and degrades on poorly splitting sources (`LinkedList`, `Stream.iterate`).
3. **Implementation:** Never run JDBC/HTTP inside `.parallelStream()`; use **Java 21 Virtual Threads** or **Project Reactor `Flux.flatMap(..., concurrency)`** for concurrent I/O across POC 1–6.
4. **Failure scenario:** An innocent `accounts.parallelStream().map(id -> accountRestClient.fetch(id))` during peak load freezes `ForkJoinPool.commonPool()`, starving `CompletableFuture` tasks across the whole microservice!
5. **Trade-off:** Reserve `parallelStream()` strictly for pure CPU-heavy array/compute crunching on large data sets (`>= 100k` compute-heavy elements).

#### 127. Explain the difference between `Optional.orElse()`, `orElseGet()` and `orElseThrow()`.
1. **Concept:** **`orElse(T defaultVal)` eagerly evaluates** its argument expression **even when `Optional` is present**! **`orElseGet(Supplier<T>)` lazily invokes** the supplier only if empty; **`orElseThrow(Supplier<X>)`** throws the supplied exception cleanly only if empty (`orElseThrow()` in JDK 10+ throws `NoSuchElementException`).
2. **Architecture:** Calling `repo.findById(id).orElse(createAndSaveDefault(id))` **ALWAYS executes `createAndSaveDefault(id)`** even on cache/DB hit, causing phantom writes, extra DB round trips, and duplicate creation bugs!
3. **Implementation:** Enforce **`orElseGet(...)`** for any method call/allocation fallback and `orElse(CONST)` strictly for pre-existing constants (`""`, `List.of()`).
4. **Failure scenario:** `orElse(restClient.fetchRemoteDefault())` fires an extra unnecessary downstream fraud/KYC HTTP call on 100% of successful local hits!
5. **Trade-off:** Lazy `orElseGet` / `orElseThrow` guarantees zero wasted work on present values cleanly.

#### 128. How would you design an immutable thread-safe Java object? Explain defensive copying and safe publication.
1. **Concept:** Make class **`final`** (or a `record`), mark all fields **`private final`**, omit all setters, perform **defensive copying in AND out** for mutable collaborators (`List.copyOf()`, `new Date(d.getTime())` inside compact constructor + accessors), and ensure **safe publication** (`final` field JMM freeze guarantee, `static` initializer, `volatile`/`AtomicReference`, or `ConcurrentHashMap`).
2. **Architecture:** Immutable domain value objects (`Money`, `ElasticBankingDocument`, `AuditSnapshot`) travel lock-free across Netty event loops, Virtual Threads, and caches without synchronization.
3. **Implementation:** Java `record`s combined with `List.copyOf` / `Map.copyOf` in compact constructors enforce structural immutability across POC 1–6 DTOs and shared observability snapshots.
4. **Failure scenario:** Declaring `final List<String> tags` without `List.copyOf(tags)` lets caller keep a reference to the passed `ArrayList` and call `callerList.add("hack")` mutating the "immutable" object asynchronously!
5. **Trade-off:** Defensive copying on small mutable inputs adds negligible O(n) copy overhead in exchange for zero concurrency race hazards anywhere in the system.

#### 129. How would you implement a high-throughput transaction processing system using Java 21 virtual threads, CompletableFuture, Kafka and database connection pooling?
1. **Concept:** Decouple fast ingestion from heavy persistence via **stateless edge validation + partitioned Kafka log + bounded consumer concurrency** using **Java 21 Virtual Threads** per independent unit, **HikariCP sized to DB CPU (plus PgBouncer/batching)**, **`Transactional Outbox` + `idempotencyKey`**, and **Resilience4j Circuit Breakers**.
2. **Architecture:** Ingress (Netty/Virtual Threads) -> Redis rate limiter & idempotency check -> writes Kafka partitioned by `accountId` -> Consumer group workers dispatch non-blocking/virtual-thread `CompletableFuture` pre-checks (bounded by `Semaphore` to protect Hikari `maximum-pool-size: 30–50`) -> JDBC batch commits (`rewriteBatchedStatements=true`) -> SSE / Outbox notifications.
3. **Implementation:** Matches this suite's end-to-end architecture combining POC 2 (`payment-platform-service`), POC 5 (`fraud-reactive-stream-service`), `saga-orchestrator` (`OutboxEventEntity`), `kafka-common`, `banking-observability` (`BankingCircuitBreakerService` + Micrometer/Tempo), and Java 21 virtual threads.
4. **Failure scenario:** Letting unbounded virtual threads hit an unthrottled 50-connection HikariCP pool directly during Kafka lag replay crashes Postgres via connection/lock thrashing—always gate downstream pools cleanly with Semaphores/Bulkheads + batch writes.
5. **Trade-off:** Partitioned Kafka + bounded Postgres batch commits + Virtual Threads scales throughput horizontally cleanly while maintaining strict per-account ordering and ACID ledger integrity.

#### 130. You are migrating a Java 8 enterprise application to Java 21. Explain your migration strategy, compatibility risks, dependency upgrades, performance testing and production rollout.
1. **Concept:** Upgrade cleanly in controlled phases rather than big-bang rewrites: **(1) Inventory & Dependency audit** (`jdeprscan`, Maven versions), **(2) Two-hop jump or direct LTS target (8 -> 17 -> 21 bytecode/libs)**, **(3) Modular encapsulation & SecurityManager fixes**, **(4) JVM GC/Virtual-Thread observability tuning**, **(5) Load/Soak regression & Canary rollout**.
2. **Architecture & Action:**
   - **Audit & Libs:** Replace removed Java EE (`javax.xml.bind`, `javax.activation` -> `jakarta.*`), upgrade Spring Boot, Hibernate, Jackson, Mockito, ByteBuddy, Lombok, and Postgres JDBC driver to Java 21-compatible versions.
   - **Strong Encapsulation (JEP 403) & Locale/TZ:** Test reflection-heavy code for `InaccessibleObjectException` (eliminate illegal `sun.misc.Unsafe` / `setAccessible`, temporary `--add-opens` only while upgrading libs), verify CLDR default locale/date formatting differences from Java 8 `COMPAT`, and remove `SecurityManager` calls.
   - **Runtime & Perf:** Switch CMS/Parallel -> G1 (or Generational ZGC for sub-ms SLAs), benchmark carefully before turning on `spring.threads.virtual.enabled=true` (check `synchronized` pinning via `-Djdk.tracePinnedThreads=full`), validate Docker container memory headroom (`-XX:MaxRAMPercentage=75`).
   - **Rollout:** Shadow / Canary (5% -> 25% -> 100%) monitored via Prometheus/Tempo p99, GC pauses, & error rates with instant Green rollback ready.
3. **Implementation:** All 21 Maven modules in `G:\enterprise-banking-suite` run natively on **JDK 21.0.11**, Spring Boot **4.2.0**, Spring Cloud **2026.0.0**, Jakarta EE namespaces, and Virtual Threads verified cleanly via `verify-all.ps1`.
4. **Failure scenario:** Deploying Java 21 blindly with old Netty/Lombok/JDBC versions or altered CLDR date/currency formatting breaks production XML/JSON timestamps or fails startup on `InaccessibleObjectException`.
5. **Trade-off:** Disciplined dependency-first upgrade + JFR/canary verification eliminates multi-year technical debt safely vs. frozen unpatched Java 8 runtimes exposed to CVEs and memory limits.

---

## How to Use These Questions for Interview Preparation

Use this **5-step Architect Framework** for every answer:

1. **Concept:** Explain the underlying mechanism cleanly in 1–2 sentences.
2. **Architecture:** Place it in the system flow (React -> Gateway -> POC Service -> Kafka/Postgres/Redis/ES).
3. **Implementation:** Reference concrete classes, hooks, annotations, and patterns from this repository.
4. **Failure scenario:** State what breaks in production (race conditions, OOM, pinning, split traces, cascading timeouts).
5. **Trade-off:** Defend *why* you selected this design over alternatives.

### Interactive Interview Session Modes

Pick a category & difficulty to practice live (`@interview` / self-drill):

| Option | Focus | Question Range |
|---|---|---|
| **Category 1** | 50 React + Spring Boot Scenarios | `Q1 – Q50` |
| **Category 2** | 30 React Advanced | `Q51 – Q80` |
| **Category 3** | 50 Java 17 & 21 | `Q81 – Q130` |
| **Category 4** | All 130 Mixed Interview Mode | `Q1 – Q130` |
| **Difficulty** | **Senior** (implementation & debugging) vs **Architect** (cross-system failure & trade-off defense) | All |

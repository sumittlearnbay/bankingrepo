# Enterprise Banking Suite — 200 System Q&A with Exact Source Code References

> **200 practical, system-anchored Questions & Answers** covering every component of `enterprise-banking-suite`: API Gateway, RS256 JWT & OAuth2 M2M Security, Shared Saga Orchestrator & Reactor/JPA Bridge, Resilience4j Circuit Breakers & Elasticsearch 8.17, Java 17/21 & Spring Core/Proxy-vs-AspectJ Labs, all 6 Banking POCs (including Spring Batch 6, AWS Lambda, Narayana XA 2PC, Kafka Streams & WebFlux Netty), Pure React 19 Hooks + Zustand 5 UIs, and Docker/Kubernetes/Helm/Istio/AWS EC2 Infrastructure. Every answer includes clickable, verified `file#Lstart-Lend` references.

## Domain Index
- **Section 1 (Q1–Q20):** Platform Topology, API Gateway, Global CORS, Rate Limiting & Edge Routing
- **Section 2 (Q21–Q40):** Security, RS256 JWT, RBAC, Keycloak OIDC & OAuth2 M2M Relay
- **Section 3 (Q41–Q60):** Shared Saga Orchestrator, Compensation, DLQ, Recovery & Reactor/JPA Flux Bridge
- **Section 4 (Q61–Q80):** Observability, RFC 9457 `ProblemDetail`, Resilience4j & Elasticsearch 8.17
- **Section 5 (Q81–Q100):** Java 17/21 Concurrency Labs, Spring Core Internals & Proxy vs AspectJ Transactions
- **Section 6 (Q101–Q120):** POC 1 (Digital Banking & KYC) & POC 2 (Real-Time Payments, Batch 6 & Lambda)
- **Section 7 (Q121–Q140):** POC 3 (Apache Camel 28 EIPs) & POC 4 (Narayana XA 2PC, Reconciliation & Batch 6)
- **Section 8 (Q141–Q160):** POC 5 (Kafka Streams & Reactive WebFlux Netty Fraud) & POC 6 (ITSM & AIOps)
- **Section 9 (Q161–Q180):** Shared Messaging (`kafka-common`, `camel-common`), React 19 Hooks (`shared-kit`) & Zustand 5
- **Section 10 (Q181–Q200):** Docker, Compose, Kubernetes, Helm, Istio Mesh, AWS EC2 & AWS Lambda Infrastructure

---

## Section 1 — Platform Topology, API Gateway, Global CORS, Rate Limiting & Edge Routing (Q1–Q20)

### Q1. How are all 22 Maven modules organized and pinned under a single parent BOM in `enterprise-banking-suite`?
**A:** The root POM inherits `spring-boot-starter-parent` (`4.2.0`), declares all Java labs, shared libraries, 7 service applications (`poc-1`–`poc-6` + `fraud-reactive-stream-service`), and `infrastructure/aws-lambda` under `<modules>`, locks Java 21 (`java.version=21`), and imports BOMs for Spring Cloud (`2026.0.0`), Apache Camel (`4.24.0`), and Narayana (`4.1.2`).
- **Source Ref:** [`pom.xml`](pom.xml#L7-L71)

### Q2. Why does the suite separate `api-gateway` on Spring WebFlux Netty (`:8080`) from downstream Spring MVC servlet POCs (`:8081–:8087`)?
**A:** Running `spring-cloud-starter-gateway-server-webflux` on Netty event loops avoids tying up OS/servlet threads during high-concurrency proxying, SSE forwarding, and Redis rate checks, while allowing each business domain to pick either MVC+Virtual Threads or pure WebFlux independently.
- **Source Ref:** [`BankingGatewayApplication.java`](shared-platform/api-gateway/src/main/java/com/banking/platform/gateway/BankingGatewayApplication.java#L17-L20), [`pom.xml`](shared-platform/api-gateway/pom.xml#L1-L32)

### Q3. How does the API Gateway configure Redis-backed per-user rate limiting without crashing anonymous requests?
**A:** `BankingGatewayApplication.userKeyResolver()` resolves the rate-limit key from the authenticated `Principal.getName()` and safely falls back to `Mono.just("anonymous")` via `.switchIfEmpty(...)` when no principal is present.
- **Source Ref:** [`BankingGatewayApplication.java`](shared-platform/api-gateway/src/main/java/com/banking/platform/gateway/BankingGatewayApplication.java#L22-L26)

### Q4. How are cross-origin React 19 UIs (`:3001`–`:3006`) permitted to call the Gateway (`:8080`) safely?
**A:** Gateway `globalcors` explicitly whitelists origins `CORS_ALLOWED_ORIGIN_1..6` (`http://localhost:3001`..`3006`), standard HTTP methods including `OPTIONS`, `"*"` headers, exposed headers `[ETag, X-Trace-Id]`, and a `3600s` preflight cache.
- **Source Ref:** [`application.yml`](shared-platform/api-gateway/src/main/resources/application.yml#L19-L33)

### Q5. Why must the shared Spring Security filter chain permit `HttpMethod.OPTIONS` even when all `/api/**` routes require RS256 JWT authentication?
**A:** Browsers send unauthenticated `OPTIONS` preflight requests before `Authorization: Bearer ...` calls across ports (`:3001` -> `:8080`). Permitting `HttpMethod.OPTIONS` in `BankingSecurityAutoConfiguration` prevents 401 rejections on CORS preflights.
- **Source Ref:** [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L75-L78)

### Q6. Why is the `poc5-fraud-reactive` route declared before `poc5-fraud` in the Gateway route table?
**A:** Route predicates evaluate in YAML order; placing `Path=/api/v1/fraud/reactive/**` (`:8088`) before the broader `Path=/api/v1/fraud/**` (`:8086`) ensures Netty WebFlux scoring requests are not swallowed by the servlet fraud engine route.
- **Source Ref:** [`application.yml`](shared-platform/api-gateway/src/main/resources/application.yml#L71-L88)

### Q7. How does the API Gateway map downstream service failures to structured JSON fallbacks?
**A:** Each route attaches a Spring Cloud `CircuitBreaker` filter (`poc1GatewayCb` through `poc6GatewayCb`, plus `poc5ReactiveGatewayCb`) with `fallbackUri: forward:/fallback/<service>` handled by `GatewayFallbackController`.
- **Source Ref:** [`application.yml`](shared-platform/api-gateway/src/main/resources/application.yml#L35-L97), [`BankingGatewayApplication.java`](shared-platform/api-gateway/src/main/java/com/banking/platform/gateway/BankingGatewayApplication.java#L28-L38)

### Q8. What exact payload does `GatewayFallbackController` return when a circuit breaker opens at the edge?
**A:** It returns HTTP `503 Service Unavailable` with JSON containing `service`, `status: "DEGRADED_CIRCUIT_OPEN"`, and an actionable retry message so React clients do not receive an opaque empty 502/504.
- **Source Ref:** [`BankingGatewayApplication.java`](shared-platform/api-gateway/src/main/java/com/banking/platform/gateway/BankingGatewayApplication.java#L29-L38)

### Q9. What default Resilience4j circuit breaker thresholds govern all 7 Gateway routes?
**A:** Under `resilience4j.circuitbreaker.configs.default`, the gateway tracks a `slidingWindowSize` of 10 calls, opens at `50%` failure rate, waits `10s` before transitioning to `HALF_OPEN`, and allows 3 probe calls in `HALF_OPEN`.
- **Source Ref:** [`application.yml`](shared-platform/api-gateway/src/main/resources/application.yml#L99-L106)

### Q10. How does `BankingGatewayTest` verify Gateway circuit-breaker fallback behavior in isolation?
**A:** It executes requests via `WebTestClient` against the gateway context (with mocked `JwtDecoder`) and asserts HTTP `503` and `"DEGRADED_CIRCUIT_OPEN"` when routed to `/fallback/poc1`.
- **Source Ref:** [`BankingGatewayTest.java`](shared-platform/api-gateway/src/test/java/com/banking/platform/gateway/BankingGatewayTest.java#L1-L34)

### Q11. How does the suite forward HTTP `/api/**` calls and live WebFlux SSE streams through Nginx on AWS EC2 without buffering stalls?
**A:** In `nginx-ec2.conf`, `location /api/` configures `proxy_http_version 1.1`, empty `Connection ""`, `proxy_buffering off`, `proxy_cache off`, and `proxy_read_timeout 3600s` so SSE `Flux` frames flush immediately to the browser.
- **Source Ref:** [`nginx-ec2.conf`](infrastructure/aws-ec2/nginx-ec2.conf#L17-L25)

### Q12. How does Nginx serve all six React 19 SPAs plus Grafana and Keycloak on port 80 under a single EC2 public IP?
**A:** It maps `/poc1/` through `/poc6/` via `alias` + `try_files ... index.html`, `/grafana/` to `grafana:3000`, `/auth/` to `keycloak:8080`, and `=` `/` to an HTML suite portal index.
- **Source Ref:** [`nginx-ec2.conf`](infrastructure/aws-ec2/nginx-ec2.conf#L5-L35)

### Q13. How does `build.ps1` guarantee Java 21 compilation on developer machines with multiple JDKs installed?
**A:** `build.ps1` auto-detects JDK 21 in standard Windows paths, sets `JAVA_HOME`, prepends `JAVA_HOME\bin` to `PATH`, and invokes Maven (`mvn`) forwarding all CLI arguments cleanly.
- **Source Ref:** [`build.ps1`](build.ps1#L1-L9)

### Q14. How does `verify-all.ps1` validate both backend microservices and frontend React apps in one pass?
**A:** It runs `build.ps1 test` across all 22 Maven modules and then executes `npm --prefix <fe> run check` across `shared-kit` and all six Vite React frontends (`poc-1`–`poc-6`), halting immediately on any non-zero exit code.
- **Source Ref:** [`verify-all.ps1`](verify-all.ps1#L1-L21)

### Q15. How are PostgreSQL databases logically isolated across Keycloak, the Saga framework, and the 6 POCs?
**A:** `init-dbs.sql` initializes 9 distinct databases on Postgres 17 (`keycloak`, `saga_core`, `poc1_account`, `poc2_payment`, `poc3_integration`, `poc4_settlement`, `poc4_ledger`, `poc5_fraud`, `poc6_itsm`), enforcing database-per-service ownership.
- **Source Ref:** [`init-dbs.sql`](infrastructure/postgres/init-dbs.sql#L1-L9)

### Q16. How do internal vs external Docker clients connect to the single-node Kafka KRaft broker?
**A:** `docker-compose.yml` exposes dual listeners: `INTERNAL://kafka:9092` for sibling containers inside the Docker network and `EXTERNAL://localhost:29092` for host-side JUnit/dev clients.
- **Source Ref:** [`docker-compose.yml`](infrastructure/compose/docker-compose.yml#L33-L44)

### Q17. Why are gRPC ports `9091–9096` separated from HTTP ports `8081–8087` across the 6 POCs?
**A:** Spring Boot runs `NettyGrpcServerFactory` alongside the servlet HTTP web server (`spring.grpc.server.port`), assigning dedicated HTTP/2 ports (`9091`–`9096`) exposed cleanly in `docker-compose.services.yml`.
- **Source Ref:** [`docker-compose.services.yml`](infrastructure/compose/docker-compose.services.yml#L20-L82), [`application.yml`](poc-1-account-management/account-platform-service/src/main/resources/application.yml#L15-L21)

### Q18. How does each POC controller keep pagination payloads consistent and bounded against memory DoS?
**A:** `/api/v1/accounts/page` and `/api/v1/payments/page` clamp incoming `size` via `Math.min(Math.max(size, 1), 100)`, apply deterministic `Sort`, and return compact records (`items`, `page`, `size`, `totalElements`, `totalPages`, `hasNext`).
- **Source Ref:** [`AccountController.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java#L118-L128), [`PaymentController.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/api/PaymentController.java#L155-L167)

### Q19. Why does `poc2-payment` point `BANKING_POC2_FX_RISK_BASE_URL` at `poc5-fraud-reactive:8088` in EC2 Compose?
**A:** During payment pre-check quotes (`GET /api/v1/payments/reactive/quote`), POC 2 makes non-blocking `WebClient` risk scoring calls to POC 5's reactive Netty fraud service (`:8088`), avoiding blocking servlet thread pools.
- **Source Ref:** [`docker-compose.ec2.yml`](infrastructure/aws-ec2/docker-compose.ec2.yml#L18-L26), [`ReactivePaymentClientAndStreamService.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/reactive/ReactivePaymentClientAndStreamService.java#L50-L72)

### Q20. What single-command helper starts local shared backing infrastructure on Windows?
**A:** `scripts/start-infra.ps1` boots PostgreSQL 17, Redis 7, Kafka KRaft, Keycloak 26, OTel Collector, Tempo, Prometheus, Grafana, and Elasticsearch 8.17 via `docker compose up -d`.
- **Source Ref:** [`start-infra.ps1`](scripts/start-infra.ps1#L1-L4)

---

## Section 2 — Security, RS256 JWT, RBAC, Keycloak OIDC & OAuth2 M2M Relay (Q21–Q40)

### Q21. How is shared JWT security automatically enabled across every servlet POC without copy-pasting configuration?
**A:** `jwt-security` registers `BankingSecurityAutoConfiguration` in Spring Boot's `AutoConfiguration.imports` with `@AutoConfiguration` and `@EnableMethodSecurity`, configuring RS256 JWT resource server validation on startup.
- **Source Ref:** [`AutoConfiguration.imports`](shared-platform/security/jwt-security/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports#L1), [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L24-L35)

### Q22. Why is CSRF disabled in `BankingSecurityAutoConfiguration` and `ReactiveSecurityAndRouterConfig`?
**A:** Both APIs enforce `SessionCreationPolicy.STATELESS` with Authorization `Bearer` JWT headers (not ambient session cookies), eliminating CSRF attack surface while allowing stateless REST/gRPC/GraphQL calls.
- **Source Ref:** [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L73-L74), [`ReactiveSecurityAndRouterConfig.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/config/ReactiveSecurityAndRouterConfig.java#L26-L28)

### Q23. Which endpoints are intentionally unauthenticated in `bankingSecurityFilterChain` vs protected?
**A:** `/actuator/health/**`, `/actuator/prometheus`, `/v3/api-docs/**`, `/swagger-ui/**`, `/graphiql`, `/graphql`, `/h2-console/**`, and `HttpMethod.OPTIONS` are `permitAll()`, while all other requests require a valid JWT (`anyRequest().authenticated()`).
- **Source Ref:** [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L75-L84)

### Q24. How are Keycloak's nested `realm_access.roles` claims translated into Spring Security `GrantedAuthority` roles?
**A:** `BankingJwtAuthenticationConverter` extracts `realm_access -> roles` and also checks `authorities`/`roles` claims, normalizing each entry with an uppercase `ROLE_` prefix so `@PreAuthorize("hasRole('ADMIN')")` works cleanly.
- **Source Ref:** [`BankingJwtAuthenticationConverter.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingJwtAuthenticationConverter.java#L16-L46)

### Q25. How does the platform enforce instant session/token revocation for stateless RS256 JWTs?
**A:** `JwtRevocationRegistry` stores revoked token `jti` IDs mapped to their expiration `Instant` in a `ConcurrentHashMap`; `buildValidator` inspects `jwt.getId()` on every request and fails with `token_revoked` if present.
- **Source Ref:** [`JwtRevocationRegistry.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/JwtRevocationRegistry.java#L7-L25), [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L57-L61)

### Q26. Beyond signature verification, what JWT claims are explicitly validated by `buildValidator`?
**A:** `buildValidator` composes Spring's `JwtValidators.createDefaultWithIssuer(issuer)` (when configured) with a custom `audience` check (`aud` claim) and the `JwtRevocationRegistry` `jti` check inside a `DelegatingOAuth2TokenValidator`.
- **Source Ref:** [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L46-L67)

### Q27. How are expected issuer URI, audience, and clock/revocation settings externalized?
**A:** `BankingJwtProperties` binds `@ConfigurationProperties(prefix = "banking.security.jwt")` (enabled via `@EnableConfigurationProperties`), making issuer and expected audience configurable per environment or Helm values.
- **Source Ref:** [`BankingJwtProperties.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingJwtProperties.java#L1-L18), [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L28-L35)

### Q28. Why do GraphQL operations still remain role-protected when `/graphql` HTTP transport is allowed at the filter level?
**A:** `BankingSecurityAutoConfiguration` enables `@EnableMethodSecurity`, and controller resolvers use `@PreAuthorize(...)` alongside service/method checks, so Spring Security rejects unauthorized operations regardless of transport.
- **Source Ref:** [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L27-L80), [`AccountController.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java#L69-L72)

### Q29. How does `oauth2-client` support Service-to-Service (M2M) calls on both blocking `RestClient` and reactive `WebClient`?
**A:** `M2MTokenRelaySupport` provides `restClientM2MInterceptor` (blocking `ClientHttpRequestInterceptor`) and `webClientM2MFilter` (non-blocking `ExchangeFilterFunction`), both acquiring tokens from `OAuth2AuthorizedClientManager` via `client_credentials`.
- **Source Ref:** [`M2MTokenRelaySupport.java`](shared-platform/security/oauth2-client/src/main/java/com/banking/platform/security/oauth2/M2MTokenRelaySupport.java#L11-L44)

### Q30. What happens in `M2MTokenRelaySupport` if Keycloak/OAuth2 returns `null` for an authorized M2M client?
**A:** Both `restClientM2MInterceptor` and `webClientM2MFilter` guard with `if (authorized != null && authorized.getAccessToken() != null)` before setting `HttpHeaders.setBearerAuth(...)`, preventing `NullPointerException` on token outage.
- **Source Ref:** [`M2MTokenRelaySupport.java`](shared-platform/security/oauth2-client/src/main/java/com/banking/platform/security/oauth2/M2MTokenRelaySupport.java#L21-L41)

### Q31. How is Keycloak pre-configured for zero-manual-setup local and EC2 startup?
**A:** `docker-compose.yml` mounts `enterprise-banking-realm.json` into Keycloak 26 with `start-dev --import-realm`, pre-creating realm `enterprise-banking`, banking roles (`CUSTOMER`, `OPERATOR`, `ADMIN`), users, and OIDC clients.
- **Source Ref:** [`docker-compose.yml`](infrastructure/compose/docker-compose.yml#L63-L79), [`enterprise-banking-realm.json`](infrastructure/keycloak/enterprise-banking-realm.json#L1-L45)

### Q32. How does the reactive Netty microservice (`poc5-fraud-reactive`) secure its endpoints separately from servlet security?
**A:** `ReactiveSecurityAndRouterConfig` annotates `@EnableWebFluxSecurity` and `@EnableReactiveMethodSecurity`, exposing `SecurityWebFilterChain` with `/actuator/**` and `/api/v1/fraud/reactive/health-router` permitted and JWT required elsewhere.
- **Source Ref:** [`ReactiveSecurityAndRouterConfig.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/config/ReactiveSecurityAndRouterConfig.java#L20-L34)

### Q33. Why does `BankingSecurityAutoConfiguration` set `frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)`?
**A:** In local/test H2 profiles, `/h2-console/**` renders HTML `<frame>` elements; `sameOrigin()` lets the H2 console render cleanly while still blocking third-party clickjacking embeds.
- **Source Ref:** [`BankingSecurityAutoConfiguration.java`](shared-platform/security/jwt-security/src/main/java/com/banking/platform/security/jwt/BankingSecurityAutoConfiguration.java#L83-L84)

### Q34. How do `JwtSecurityTest` tests verify role extraction, audience failure, and JTI revocation without starting Keycloak?
**A:** `JwtSecurityTest` mints synthetic Spring `Jwt` instances and passes them through `BankingJwtAuthenticationConverter` and `buildValidator`, asserting `ROLE_` grants, `"invalid_audience"` failures, and `"token_revoked"` rejection after `revoke(jti, exp)`.
- **Source Ref:** [`JwtSecurityTest.java`](shared-platform/security/jwt-security/src/test/java/com/banking/platform/security/jwt/JwtSecurityTest.java#L1-L55)

### Q35. How do POC integration tests stub RS256 `JwtDecoder` while still exercising full RBAC `@PreAuthorize` filters?
**A:** Each POC test class (`Poc1AccountTest`, `Poc2PaymentTest`, `Poc4SettlementTest`, etc.) defines a `@TestConfiguration MockJwtConfig` returning a test `JwtDecoder` and passes `SecurityMockMvcRequestPostProcessors.jwt().authorities(...)` to `MockMvc`.
- **Source Ref:** [`Poc2PaymentTest.java`](poc-2-payment-platform/payment-platform-service/src/test/java/com/banking/poc2/Poc2PaymentTest.java#L60-L66), [`Poc4SettlementTest.java`](poc-4-settlement-platform/settlement-service/src/test/java/com/banking/poc4/Poc4SettlementTest.java#L46-L55)

### Q36. How does Istio reinforce JWT security inside the Kubernetes service mesh layer?
**A:** `banking-mesh-policies.yaml` pairs `PeerAuthentication` (`STRICT` mTLS), `RequestAuthentication` pointing to Keycloak's cluster JWKS URI, and `AuthorizationPolicy` requiring `requestPrincipals: ["*"]`.
- **Source Ref:** [`banking-mesh-policies.yaml`](infrastructure/istio/banking-mesh-policies.yaml#L1-L47)

### Q37. What roles restrict high-risk settlement & admin endpoints versus customer operations?
**A:** Customer-facing endpoints (`/api/v1/accounts/**`, `/api/v1/payments/**`) allow `hasAnyRole('CUSTOMER','OPERATOR','ADMIN')`, whereas settlement/batch execution in `SettlementController` strictly restricts to `hasAnyRole('OPERATOR','ADMIN')`.
- **Source Ref:** [`AccountController.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java#L70-L72), [`SettlementController.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/api/SettlementController.java#L65-L67)

### Q38. How does `ReactiveFraudController` prevent unauthenticated WebFlux SSE subscriptions (`GET /api/v1/fraud/reactive/alerts/stream`)?
**A:** Because `ReactiveSecurityAndRouterConfig` permits only health/actuator paths, SSE stream requests pass through `oauth2ResourceServer().jwt()` before upgrading/streaming `Flux<FraudAlertEvent>`.
- **Source Ref:** [`ReactiveSecurityAndRouterConfig.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/config/ReactiveSecurityAndRouterConfig.java#L29-L33), [`ReactiveFraudController.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/api/ReactiveFraudController.java#L17-L49)

### Q39. How does the API Gateway validate JWTs symmetrically with downstream microservices?
**A:** Gateway `application.yml` configures `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` pointing to Keycloak (`http://localhost:8180/realms/enterprise-banking/protocol/openid-connect/certs` or `KEYCLOAK_JWKS_URI`), rejecting bad tokens before routing downstream.
- **Source Ref:** [`application.yml`](shared-platform/api-gateway/src/main/resources/application.yml#L11-L15)

### Q40. What mechanism attaches the JWT automatically to React Axios requests without duplicating header logic in every POC?
**A:** `useAxiosInterceptor()` in `shared-kit` registers an Axios request interceptor injecting `Authorization: Bearer ${token}` and a response interceptor handling `401` single-flight refresh.
- **Source Ref:** [`hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js#L80-L115)

---

## Section 3 — Shared Saga Orchestrator, Compensation, DLQ, Recovery & Reactor/JPA Flux Bridge (Q41–Q60)

### Q41. What lifecycle states does a persistent Saga transition through in `SagaModels.SagaStatus`?
**A:** Every `SagaInstance` tracks `STARTED`, `IN_PROGRESS`, `COMPENSATING`, `COMPLETED`, `COMPENSATED`, and `FAILED_DLQ` (Dead-Letter Queue when even compensation fails).
- **Source Ref:** [`SagaModels.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaModels.java#L1-L45)

### Q42. How does `SagaOrchestrator.startOrGet` prevent duplicate Saga execution across retries or network timeouts?
**A:** Before creating a new instance, `startOrGet` queries `idempotencyManager.findExisting(idempotencyKey)` backed by a unique `idempotencyKey` constraint, logs `IDEMPOTENT_HIT` in `SagaAuditEntry`, and returns the existing `SagaInstance`.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L43-L54)

### Q43. How are step progress checkpoints persisted so crashed sagas don't repeat completed steps?
**A:** After each step succeeds, `driveForward` updates `instance.setCurrentStepIndex(i)` and saves `SagaInstance` plus a `STEP_COMPLETED` `SagaAuditEntry`, so recovery resumes cleanly from `currentStepIndex + 1`.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L78-L87)

### Q44. How does `SagaOrchestrator` implement bounded retries with configurable backoff per step?
**A:** `executeWithRetry` loops up to `RetryPolicy.maxAttempts()` (default 3 attempts, 25ms backoff), evaluates `timeoutHandler.executeWithTimeout(step, ctx)`, retries only if `res.retryable()` is true, and records `RETRY_SCHEDULED` audit entries.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L100-L123), [`SagaModels.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaModels.java#L47-L48)

### Q45. In what order are compensating transactions executed when step `i` fails terminally?
**A:** `driveForward` calls `compensateFrom(instance, def, i - 1, ...)`, which walks strictly backward from `lastCompletedIndex` down to `0`, invoking every non-null `compensationHandler` and persisting `COMPENSATED` audit logs.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L88-L90), [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L125-L145)

### Q46. What happens if a Saga's compensation handler itself throws an exception?
**A:** `compensateFrom` catches the compensation failure, sets `SagaStatus.FAILED_DLQ`, records a `SagaDeadLetter` entry via `DeadLetterHandler`, and emits a `FAILED_DLQ` `SagaLifecycleEvent` for manual SRE/ops intervention.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L135-L144), [`SagaSupportComponents.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaSupportComponents.java#L1-L70)

### Q47. How does the suite recover orphaned `IN_PROGRESS` or `COMPENSATING` sagas after a microservice JVM crash?
**A:** `SagaOrchestrator.recoverInterruptedSagas` queries `stateRepo.findByStatusIn(List.of(IN_PROGRESS, COMPENSATING))`, records `RESUMING`, and either resumes `compensateFrom` or `driveForward` depending on persisted state.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L59-L71)

### Q48. How do all 6 POCs register their custom Saga state machines at startup?
**A:** Each POC's Saga service (e.g., `OnboardingSagaService`, `PaymentSagaService`, `SettlementSagaService`, `IncidentAutomationSagaService`) uses `@PostConstruct` to call `orchestrator.registerDefinition(new SagaDefinition(SAGA_TYPE, steps, retryPolicy))`.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L22-L41), [`SettlementSagaService.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/service/SettlementSagaService.java#L35-L48)

### Q49. How are nested `@Entity` and `JpaRepository` classes in `SagaModels` and `SagaRepositories` discovered by each POC?
**A:** Every POC's `@SpringBootApplication` main class explicitly declares `@ComponentScan({"com.banking.pocX", "com.banking.platform.saga"})`, `@EntityScan(basePackageClasses = {..., SagaModels.class})`, and `@EnableJpaRepositories(..., considerNestedRepositories = true)`.
- **Source Ref:** [`Poc2PaymentApplication.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/Poc2PaymentApplication.java#L11-L18), [`SagaRepositories.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaRepositories.java#L1-L25)

### Q50. Why did the platform create `FluxRepository<T, ID>` and `JpaFluxRepository<T, ID>` instead of replacing JPA with R2DBC everywhere?
**A:** Replacing JPA with R2DBC breaks JDBC-dependent JTA/XA 2PC (`Narayana`), Hibernate `@Version`, and `JdbcJobRepository`. `JpaFluxRepository` wraps any `JpaRepository` safely on `Schedulers.boundedElastic()`, keeping ACID transactions intact while exposing `Mono`/`Flux` reactive APIs.
- **Source Ref:** [`FluxRepository.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/FluxRepository.java#L1-L30), [`JpaFluxRepository.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/JpaFluxRepository.java#L14-L66)

### Q51. How does `JpaFluxRepository.findByIdMono` handle missing rows cleanly without emitting `null`?
**A:** Reactive Streams forbids `null` emissions. `findByIdMono` wraps `Mono.defer(() -> Mono.justOrEmpty(jpaRepository.findById(id)))` on `Schedulers.boundedElastic()`, returning `Mono.empty()` when absent.
- **Source Ref:** [`JpaFluxRepository.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/JpaFluxRepository.java#L31-L36)

### Q52. How does `JpaFluxRepository.saveAllFlux(Publisher<? extends T>)` save reactive streams back to PostgreSQL/H2?
**A:** It wraps `Flux.from(entities)` with `.flatMap(entity -> Mono.fromCallable(() -> jpaRepository.save(entity)).subscribeOn(Schedulers.boundedElastic()))`, off-loading blocking JDBC saves safely per item.
- **Source Ref:** [`JpaFluxRepository.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/JpaFluxRepository.java#L50-L54)

### Q53. Which Reactor `Mono` combination operators are demonstrated in `ReactiveOperatorsSupport.executeAllOperatorsDemo`?
**A:** It showcases `Mono.just`, `Mono.defer`, `Mono.fromCallable`, `filter().switchIfEmpty(...)`, `defaultIfEmpty(...)`, `Mono.zip` (combining 5 Monos), `Mono.when`, and `Mono.firstWithValue` (hedged/racing calls).
- **Source Ref:** [`ReactiveOperatorsSupport.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java#L94-L140)

### Q54. Which Reactor `Flux` combination and transformation operators are exercised in `ReactiveOperatorsSupport`?
**A:** It chains `Flux.concat`, `Flux.merge`, `Flux.zip`, `flatMapMany`, `concatMap`, `buffer(2)`, `take(3)`, `distinct()`, `reduce(0, Integer::sum)`, and `collectList()`.
- **Source Ref:** [`ReactiveOperatorsSupport.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java#L115-L165)

### Q55. How does `ReactiveOperatorsSupport.subscribeWithBackpressure` enforce explicit Reactive Streams demand (`Subscription.request`)?
**A:** It calls `publisher.subscribe(new Subscriber<>() { ... })`, requests `Math.max(1, batchSize)` items in `onSubscribe`, replenishes `request(1)` inside `onNext`, and awaits `CountDownLatch` completion.
- **Source Ref:** [`ReactiveOperatorsSupport.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/ReactiveOperatorsSupport.java#L42-L85)

### Q56. How is step timeout enforcement implemented inside `TimeoutHandler`?
**A:** `TimeoutHandler` executes each `SagaStep` with a bounded timeout on virtual-thread/executor futures so a hung partner call throws `TimeoutException` instead of blocking the saga indefinitely.
- **Source Ref:** [`SagaSupportComponents.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaSupportComponents.java#L20-L55), [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L104-L115)

### Q57. Which 6 concrete `*FluxRepository` classes extend `JpaFluxRepository` across POC 1 through POC 6?
**A:** `AccountFluxRepository` (POC 1), `PaymentFluxRepository` (POC 2), `IntegrationFluxRepository` (POC 3), `SettlementFluxRepository` (POC 4), `FraudFluxRepository` (POC 5), and `IncidentFluxRepository` (POC 6), plus `ReactiveFraudFluxRepository` (POC 5 Netty).
- **Source Ref:** [`AccountFluxRepository.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/reactive/AccountFluxRepository.java#L1-L13), [`PaymentFluxRepository.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/reactive/PaymentFluxRepository.java#L1-L13)

### Q58. How does `SagaOrchestratorTest` verify compensation ordering, DLQ escalation, and interrupted recovery?
**A:** It executes happy-path sagas, failure triggers asserting reverse compensation audit entries, compensation failures creating `SagaDeadLetter` rows, and simulated `IN_PROGRESS` crashes recovered by `recoverInterruptedSagas`.
- **Source Ref:** [`SagaOrchestratorTest.java`](shared-platform/saga-framework/saga-orchestrator/src/test/java/com/banking/platform/saga/SagaOrchestratorTest.java#L1-L108)

### Q59. What happens when a step returns a non-retryable `StepResult.terminalFailure(...)`?
**A:** `executeWithRetry` checks `if (res.success() || !res.retryable() || attempt == maxAttempts) return res;`, skipping remaining retry attempts immediately to start reverse compensation faster.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L105-L107)

### Q60. How does `SagaEventPublisher` decouple internal saga orchestration from downstream notifications?
**A:** `SagaOrchestrator` publishes `SagaLifecycleEvent` (`STARTED`, `COMPLETED`, `FAILED_DLQ`) via `eventPublisher.publish(...)`, enabling metrics/event listeners without coupling `SagaOrchestrator` to Kafka or SSE directly.
- **Source Ref:** [`SagaOrchestrator.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaOrchestrator.java#L52-L96), [`SagaSupportComponents.java`](shared-platform/saga-framework/saga-orchestrator/src/main/java/com/banking/platform/saga/SagaSupportComponents.java#L55-L75)

---

## Section 4 — Observability, RFC 9457 `ProblemDetail`, Resilience4j & Elasticsearch 8.17 (Q61–Q80)

### Q61. How are global exception handling, Resilience4j, and Elasticsearch auto-configured across all 6 POCs?
**A:** `banking-observability` declares both `BankingGlobalExceptionAutoConfiguration` and `BankingResilienceAndSearchAutoConfiguration` in its Spring Boot `AutoConfiguration.imports` file.
- **Source Ref:** [`AutoConfiguration.imports`](shared-platform/observability/banking-observability/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports#L1-L2)

### Q62. Why is `BankingGlobalExceptionHandler` guarded with `@ConditionalOnWebApplication(type = SERVLET)`?
**A:** MVC-specific exceptions (`MethodArgumentNotValidException`, `HttpMessageNotReadableException`, `MaxUploadSizeExceededException`) belong to Spring WebMVC; guarding by `SERVLET` prevents bean registration conflicts in POC 5's reactive Netty WebFlux app.
- **Source Ref:** [`BankingGlobalExceptionAutoConfiguration.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java#L28-L35)

### Q63. How does `BankingGlobalExceptionHandler` format Jakarta Bean Validation failures for React form highlighting?
**A:** `handleValidation` catches `MethodArgumentNotValidException`, builds an HTTP `400 Bad Request` `ProblemDetail` (`validation-failed`), populates a `fieldErrors` list of `{field, message}`, and stamps `traceId` for tracing.
- **Source Ref:** [`BankingGlobalExceptionAutoConfiguration.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java#L45-L56)

### Q64. How does the backend report concurrent `@Version` optimistic lock collisions cleanly to clients?
**A:** When JPA throws `OptimisticLockingFailureException` (e.g., two operators editing the same account/wallet/settlement version), `handleOptimisticLock` returns HTTP `409 Conflict` with error title `"Optimistic Locking Conflict"` and `"optimistic-lock-conflict"`.
- **Source Ref:** [`BankingGlobalExceptionAutoConfiguration.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java#L63-L68)

### Q65. What HTTP status codes are emitted for malformed JSON payloads and oversized KYC file uploads?
**A:** `handleMalformedJson` (`HttpMessageNotReadableException`) emits `400 Bad Request` (`"malformed-json"`), and `handleMaxUpload` (`MaxUploadSizeExceededException`) emits `413 Payload Too Large` (`"payload-too-large"`).
- **Source Ref:** [`BankingGlobalExceptionAutoConfiguration.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java#L57-L74)

### Q66. How is the OpenTelemetry `traceId` attached to every `ProblemDetail` and domain metric?
**A:** Both `BankingGlobalExceptionHandler.resolveTraceId()` and `BankingTelemetrySupport.currentTraceId()` query `Tracer.currentSpan().context().traceId()` (falling back to `"no-active-trace"`), exposing `traceId` in JSON errors and Grafana Tempo lookups.
- **Source Ref:** [`BankingGlobalExceptionAutoConfiguration.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java#L83-L90), [`BankingTelemetrySupport.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingTelemetrySupport.java#L17-L28)

### Q67. How are Resilience4j Circuit Breaker metrics automatically exported to Prometheus across services?
**A:** `BankingResilienceAndSearchAutoConfiguration.bankingCircuitBreakerRegistry` binds `TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry)` to Micrometer's `MeterRegistry` whenever present.
- **Source Ref:** [`BankingResilienceAndSearchAutoConfiguration.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingResilienceAndSearchAutoConfiguration.java#L22-L38)

### Q68. What sliding window and open-state timings are configured in the shared `CircuitBreakerRegistry`?
**A:** `bankingCircuitBreakerRegistry` configures a 10-call sliding window (`minimumNumberOfCalls=5`), `50%` failure rate threshold, `5s` `waitDurationInOpenState`, and 3 permitted calls in `HALF_OPEN` state.
- **Source Ref:** [`BankingResilienceAndSearchAutoConfiguration.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingResilienceAndSearchAutoConfiguration.java#L25-L31)

### Q69. How does `BankingCircuitBreakerService` wrap both reactive `Mono<T>` pipelines and blocking `Supplier<T>` calls?
**A:** `executeProtected` applies `.transformDeferred(CircuitBreakerOperator.of(cb)).onErrorResume(fallback)` for WebFlux `Mono`s, while `executeBlocking` runs `cb.executeSupplier(upstream)` inside a try/catch invoking `fallback.apply(ex)`.
- **Source Ref:** [`BankingCircuitBreakerService.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/resilience/BankingCircuitBreakerService.java#L37-L57)

### Q70. How can operators or tests inspect live circuit breaker metrics (`state`, `failureRate`, `notPermittedCalls`)?
**A:** `BankingCircuitBreakerService.snapshot(name)` returns a `CircuitBreakerSnapshot` record exposed by `/circuit-breaker` controllers in all 6 POCs, while `reset(name)` resets metrics.
- **Source Ref:** [`BankingCircuitBreakerService.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/resilience/BankingCircuitBreakerService.java#L59-L74)

### Q71. What Elasticsearch 8.17 document structure (`ElasticBankingDocument`) is shared across all 6 POCs?
**A:** `ElasticBankingDocument` is a Spring Data `@Document(indexName = "banking-records")` Java record containing `@Id String id`, keyword `poc`, `entityType`, `status`, full-text `title` & `content`, `Date indexedAt`, and `Map<String, Object> attributes`.
- **Source Ref:** [`ElasticBankingDocument.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/ElasticBankingDocument.java#L11-L21)

### Q72. How does `BankingElasticSearchService.indexDocument` ensure zero data loss when Elasticsearch (`:9200`) is offline?
**A:** It first writes the normalized document into a thread-safe `localMirror` (`ConcurrentHashMap<index, ConcurrentHashMap<id, ElasticBankingDocument>>`) and then executes `PUT /{index}/_doc/{id}` inside `elasticsearch-{index}` Circuit Breaker with fallback returning the document.
- **Source Ref:** [`BankingElasticSearchService.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java#L49-L76)

### Q73. What Elasticsearch Query DSL does `BankingElasticSearchService.search` issue?
**A:** Empty queries send `match_all` (`size: 25`); non-empty queries build a `multi_match` DSL across `["id^2", "title^2", "content", "status", "entityType", "poc"]`, boosting `id` and `title` 2x.
- **Source Ref:** [`BankingElasticSearchService.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java#L78-L93)

### Q74. What happens during `BankingElasticSearchService.search` if Elasticsearch fails 3–5 times consecutively?
**A:** `elasticsearch-{index}` Circuit Breaker transitions from `CLOSED` to `OPEN`, short-circuiting HTTP calls without hitting `:9200` and returning `source="ELASTICSEARCH_CB_FALLBACK"` from `searchLocalMirror`.
- **Source Ref:** [`BankingElasticSearchService.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/search/BankingElasticSearchService.java#L94-L116), [`BankingResilienceAndElasticTest.java`](shared-platform/observability/banking-observability/src/test/java/com/banking/platform/resilience/BankingResilienceAndElasticTest.java#L65-L83)

### Q75. Which Elasticsearch index names map to each POC?
**A:** POC 1 uses `poc1-accounts`, POC 2 uses `poc2-payments`, POC 3 uses `poc3-integrations`, POC 4 uses `poc4-settlements`, POC 5 uses `poc5-fraud-cases` + `poc5-reactive-alerts`, and POC 6 uses `poc6-incidents`.
- **Source Ref:** [`ReactivePaymentClientAndStreamService.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/reactive/ReactivePaymentClientAndStreamService.java#L31-L32), [`ReactiveFraudScoringService.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/service/ReactiveFraudScoringService.java#L36-L37)

### Q76. Why is Elasticsearch (`elasticsearch:8.17.4`) run with `discovery.type=single-node` and `xpack.security.enabled=false` in Docker Compose?
**A:** Local and single-host EC2 developer environments need quick cold-start with capped JVM heap (`-Xms512m -Xmx512m`) and zero TLS bootstrap friction while exposing HTTP `:9200`.
- **Source Ref:** [`docker-compose.yml`](infrastructure/compose/docker-compose.yml#L124-L139)

### Q77. How does OpenTelemetry trace ingestion flow from microservices to Grafana?
**A:** Services export OTLP spans to `otel-collector` (`:4317` gRPC / `:4318` HTTP), which forwards traces to `tempo` (`:3200`); Grafana provisions both Prometheus and Tempo datasources automatically.
- **Source Ref:** [`docker-compose.yml`](infrastructure/compose/docker-compose.yml#L81-L123), [`otel-collector-config.yaml`](infrastructure/opentelemetry/otel-collector-config.yaml#L1-L29), [`tempo.yaml`](infrastructure/tempo/tempo.yaml#L1-L17)

### Q78. How are Prometheus scrape targets and Grafana dashboards provisioned without manual clicks?
**A:** `prometheus.yml` scrapes `/actuator/prometheus` across all services, `dashboards.yml` + `datasources.yml` auto-load 6 pre-built JSON dashboards (`poc1-accounts.json`..`poc6-itsm.json`) into Grafana on boot.
- **Source Ref:** [`prometheus.yml`](infrastructure/prometheus/prometheus.yml#L1-L18), [`dashboards.yml`](infrastructure/grafana/provisioning/dashboards/dashboards.yml#L1-L10), [`poc2-payments.json`](infrastructure/grafana/dashboards/poc2-payments.json#L1-L30)

### Q79. How does `BankingGlobalExceptionHandler` prevent internal SQL/stack-trace leakage on unhandled `IllegalArgumentException`?
**A:** `handleIllegalArgument` safely translates domain validation and magic-byte errors (`ex.getMessage()`) into `400 Bad Request` `"bad-request"` `ProblemDetail` payloads stamped with `traceId`, keeping stack traces inside server logs.
- **Source Ref:** [`BankingGlobalExceptionAutoConfiguration.java`](shared-platform/observability/banking-observability/src/main/java/com/banking/platform/observability/BankingGlobalExceptionAutoConfiguration.java#L76-L81)

### Q80. How does `BankingResilienceAndElasticTest` verify Circuit Breaker state transitions (`CLOSED` -> `OPEN`) deterministically?
**A:** It instantiates a `CircuitBreakerRegistry` with `slidingWindowSize(3)`, sends 3 failing `ExchangeFunction` searches to trip the breaker, asserts `state == "OPEN"`, and verifies a 4th call with `esOk` short-circuits via `notPermittedCalls >= 1`.
- **Source Ref:** [`BankingResilienceAndElasticTest.java`](shared-platform/observability/banking-observability/src/test/java/com/banking/platform/resilience/BankingResilienceAndElasticTest.java#L25-L83)

---

## Section 5 — Java 17/21 Concurrency Labs, Spring Core Internals & Proxy vs AspectJ (Q81–Q100)

### Q81. How does `java17-compat` enforce strict Java 17 bytecode compatibility inside a Java 21 monorepo?
**A:** `java17-compat/pom.xml` passes `--release 17` to the compiler plugin so Java 21 APIs cannot accidentally slip into Java 17-compatible libraries.
- **Source Ref:** [`pom.xml`](java-spring-lab/java17-compat/pom.xml#L1-L25)

### Q82. How does `TransferCommand` validate monetary transfer invariants at construction time using a Java 17 compact constructor?
**A:** `BankingDomain17.TransferCommand` validates non-blank IDs, positive `amount`, and `fromAccount != toAccount` inside `public TransferCommand { ... }` before assigning immutable fields.
- **Source Ref:** [`BankingDomain17.java`](java-spring-lab/java17-compat/src/main/java/com/banking/lab/java17/BankingDomain17.java#L14-L20)

### Q83. How does `BankingDomain17` combine `sealed interface` and pattern-matching `switch` for exhaustiveness?
**A:** `PaymentOutcome` `permits Approved, Rejected, PendingReview`, and `describeOutcome` switches over all three record types so adding a fourth subtype triggers a compile error if unhandled.
- **Source Ref:** [`BankingDomain17.java`](java-spring-lab/java17-compat/src/main/java/com/banking/lab/java17/BankingDomain17.java#L22-L38)

### Q84. What Java 17 Stream, `Optional`, and Text Block helpers are verified in `BankingDomain17Test`?
**A:** It tests ISO 20022 formatted text blocks (`iso20022JsonTemplate`), `switch` expressions (`routingPriority`), stream `.filter().collect(Collectors.toUnmodifiableList())`, `summarizeHighValue`, and `Optional.map`/`orElse`.
- **Source Ref:** [`BankingDomain17.java`](java-spring-lab/java17-compat/src/main/java/com/banking/lab/java17/BankingDomain17.java#L40-L81), [`BankingDomain17Test.java`](java-spring-lab/java17-compat/src/test/java/com/banking/lab/java17/BankingDomain17Test.java#L1-L49)

### Q85. Why does `ConcurrencyPrimitivesLab.executeBlockingIoTasks` outperform fixed platform pools on high-concurrency blocking I/O?
**A:** Running 200 tasks that sleep 30ms on `Executors.newVirtualThreadPerTaskExecutor()` executes all 200 concurrently on carrier threads (~30–60ms total), whereas `Executors.newFixedThreadPool(8)` queues 25 batches (~750ms+ total).
- **Source Ref:** [`ConcurrencyPrimitivesLab.java`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/ConcurrencyPrimitivesLab.java#L28-L59)

### Q86. Why is `ReentrantLock` preferred over `synchronized` for blocking wallet debits on Java 21 Virtual Threads?
**A:** On Java 21, `synchronized` blocks pin the carrier OS thread when blocking operations occur inside; `ReentrantLock` unmounts the virtual thread cleanly while guaranteeing mutual exclusion in `LockedAccountBalance.debit`.
- **Source Ref:** [`ConcurrencyPrimitivesLab.java`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/ConcurrencyPrimitivesLab.java#L64-L89)

### Q87. How does `ScarceConnectionPoolGate` bound concurrent DB access safely under virtual thread bursts?
**A:** Virtual threads make it easy to spawn 10,000 tasks that could overwhelm a Postgres connection pool. `ScarceConnectionPoolGate` uses a fair `new Semaphore(maxConnections, true)` (`acquire()`/`release()`) to enforce backpressure.
- **Source Ref:** [`ConcurrencyPrimitivesLab.java`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/ConcurrencyPrimitivesLab.java#L98-L121)

### Q88. How does `parallelScoringWithCompletableFuture` aggregate independent fraud rule scores safely?
**A:** It fans out async `CompletableFuture.supplyAsync(..., virtualExecutor)`, merges results atomically into a `ConcurrentHashMap`, waits via `CompletableFuture.allOf(...).join()`, and reduces total scores into `MapSummary`.
- **Source Ref:** [`ConcurrencyPrimitivesLab.java`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/ConcurrencyPrimitivesLab.java#L137-L157)

### Q89. How does `Java21LanguageLab` use Java 21 Record Patterns with guarded `when` clauses?
**A:** `routeWithRecordPattern` deconstructs `AccountEvent` records inline inside `switch` (`case Transfer(var from, var to, var amt) when amt.compareTo(10_000) >= 0 -> "HIGH_VALUE_WIRE..."`), dispatching without `instanceof` casts.
- **Source Ref:** [`Java21LanguageLab.java`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/Java21LanguageLab.java#L16-L34)

### Q90. How do `SequencedCollection` and `SequencedMap` simplify audit step ordering in Java 21?
**A:** `auditLogEndpoints` retrieves `.getFirst()`/`.getLast()` directly without `.size() - 1` indexing, and `orderedSagaCheckpoints` uses `LinkedHashMap` `putFirst`/`putLast`/`firstEntry`/`lastEntry`.
- **Source Ref:** [`Java21LanguageLab.java`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/Java21LanguageLab.java#L36-L47)

### Q91. How does `Java21LanguageLab.evaluateWithStructuredConcurrency` replace `ThreadLocal` leaks and orphaned subtasks?
**A:** It binds immutable `ScopedValue<String> TENANT_CONTEXT` via `ScopedValue.where(...).call(...)` and forks `accountFuture` + `riskFuture` inside `StructuredTaskScope.ShutdownOnFailure`, cancelling siblings automatically if one fails (`scope.join().throwIfFailed()`).
- **Source Ref:** [`Java21LanguageLab.java`](java-spring-lab/java21-concurrency/src/main/java/com/banking/lab/concurrency/Java21LanguageLab.java#L49-L73), [`Java21AndConcurrencyTest.java`](java-spring-lab/java21-concurrency/src/test/java/com/banking/lab/concurrency/Java21AndConcurrencyTest.java#L1-L70)

### Q92. What Spring Core lifecycle extension points are implemented in `CoreInternalsDemo`?
**A:** It demonstrates `BeanPostProcessor` (`LifecycleTrackerBean`), `@Scope("prototype")` (`PrototypeRequestToken`), `@Profile("sandbox")` vs `@ConditionalOnProperty` (`ProfileAndConditionalConfig`), and an `@Around("@annotation(AuditTimed)")` AOP aspect (`AuditTimedAspect`).
- **Source Ref:** [`CoreInternalsDemo.java`](java-spring-lab/spring-core-templates/src/main/java/com/banking/lab/springcore/CoreInternalsDemo.java#L37-L98)

### Q93. What crucial timing difference does `DomainEventListener` demonstrate between `@EventListener` and `@TransactionalEventListener(AFTER_COMMIT)`?
**A:** `@EventListener` runs synchronously mid-transaction (even if the transaction later rolls back), whereas `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` fires only if the DB commit succeeds.
- **Source Ref:** [`CoreInternalsDemo.java`](java-spring-lab/spring-core-templates/src/main/java/com/banking/lab/springcore/CoreInternalsDemo.java#L103-L130)

### Q94. How does `TemplatesAndWebLab` showcase Spring Boot's HTTP, Data, and Messaging client ecosystem side-by-side?
**A:** It wires `RestTemplate`, fluent `RestClient.Builder`, reactive `WebClient.Builder`, `JdbcTemplate` + `TransactionTemplate` rollback demo (`saveQuoteInTransaction`), plus `KafkaTemplate`, `RedisTemplate`, `StringRedisTemplate`, and `JmsTemplate`.
- **Source Ref:** [`TemplatesAndWebLab.java`](java-spring-lab/spring-core-templates/src/main/java/com/banking/lab/springcore/TemplatesAndWebLab.java#L42-L115), [`SpringCoreAndTemplatesTest.java`](java-spring-lab/spring-core-templates/src/test/java/com/banking/lab/springcore/SpringCoreAndTemplatesTest.java#L1-L75)

### Q95. Why does `ProxyTxConfig.processWithSelfInvocationFailure` fail to start a `REQUIRES_NEW` audit transaction when saving fails?
**A:** Calling `this.recordAuditRequiresNewSelf(refId)` directly bypasses Spring's dynamic JDK/CGLIB AOP proxy. When the outer `REQUIRED` transaction throws and rolls back, the self-invoked audit row rolls back with it.
- **Source Ref:** [`ProxyTxConfig.java`](java-spring-lab/tx-proxy-vs-aspectj/src/main/java/com/banking/lab/tx/proxy/ProxyTxConfig.java#L51-L61)

### Q96. How does `ProxyTxConfig.processWithDelegateFix` resolve the `@Transactional` self-invocation pitfall under standard Spring AOP proxies?
**A:** It extracts `recordAuditInNewTx` (`Propagation.REQUIRES_NEW`) into a separate Spring bean (`AuditDelegateService`), so the call crosses the proxy boundary and commits the audit row independently even after outer rollback.
- **Source Ref:** [`ProxyTxConfig.java`](java-spring-lab/tx-proxy-vs-aspectj/src/main/java/com/banking/lab/tx/proxy/ProxyTxConfig.java#L25-L68)

### Q97. How does `tx-proxy-vs-aspectj` solve self-invocation *without* delegating to another bean?
**A:** Using `aspectj-maven-plugin` compile-time weaving (`AdviceMode.ASPECTJ` in `AspectJTxConfig`), `AnnotationTransactionAspect` weaves bytecode directly into `AspectJPaymentService` so even `this.recordAuditRequiresNewSelf(...)` honors `REQUIRES_NEW`.
- **Source Ref:** [`AspectJTxConfig.java`](java-spring-lab/tx-proxy-vs-aspectj/src/main/java/com/banking/lab/tx/aspectj/AspectJTxConfig.java#L19-L45), [`pom.xml`](java-spring-lab/tx-proxy-vs-aspectj/pom.xml#L1-L58)

### Q98. Why does `rollbackOnCheckedException` specify `rollbackFor = CheckedBusinessException.class` while `commitDespiteNonFatalWarning` uses `noRollbackFor`?
**A:** By default Spring `@Transactional` rolls back only on unchecked `RuntimeException`/`Error`; `rollbackFor` forces rollback on checked exceptions, while `noRollbackFor` commits despite a non-fatal exception.
- **Source Ref:** [`ProxyTxConfig.java`](java-spring-lab/tx-proxy-vs-aspectj/src/main/java/com/banking/lab/tx/proxy/ProxyTxConfig.java#L70-L81)

### Q99. How does `ProxyVsAspectJTransactionTest` prove the behavioral difference between Spring Proxy and AspectJ CTW?
**A:** It asserts that `processWithSelfInvocationFailure` leaves 0 audit rows on outer exception, whereas `processWithDelegateFix` and `processWithAspectJSelfInvocation` both persist 1 committed audit row alongside 0 payment rows.
- **Source Ref:** [`ProxyVsAspectJTransactionTest.java`](java-spring-lab/tx-proxy-vs-aspectj/src/test/java/com/banking/lab/tx/ProxyVsAspectJTransactionTest.java#L1-L72)

### Q100. How does `ProxyTxConfig.countPaymentsReadOnly` optimize read queries?
**A:** Annotating `@Transactional(readOnly = true)` hints to Hibernate/JDBC to skip dirty-checking snapshots and allows DB drivers/connection pools to route reads safely without write overhead.
- **Source Ref:** [`ProxyTxConfig.java`](java-spring-lab/tx-proxy-vs-aspectj/src/main/java/com/banking/lab/tx/proxy/ProxyTxConfig.java#L82-L86)

---

## Section 6 — POC 1 (Digital Banking & KYC) & POC 2 (Real-Time Payments, Batch 6 & Lambda) (Q101–Q120)

### Q101. What Saga steps and compensation handlers execute during customer onboarding in POC 1?
**A:** `OnboardingSagaService` runs `VALIDATE_IDENTITY -> CREATE_CUSTOMER -> VERIFY_KYC (Camel) -> CREATE_ACCOUNT <-> cancelAccount -> ACTIVATE_ACCOUNT -> PUBLISH_ACCOUNT_EVENT`. If KYC fails, `cancelAccount` transitions account status to `CANCELLED_MANUAL_REVIEW`.
- **Source Ref:** [`OnboardingSagaService.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/service/OnboardingSagaService.java#L41-L130)

### Q102. How does `KycCamelRoutes` prevent external KYC provider saturation during onboarding spikes?
**A:** `OnboardingSagaService` invokes `direct:kycVerify` via Camel `ProducerTemplate`, and `KycCamelRoutes` acquires a fair `new Semaphore(5, true)` permit before checking KYC approval, capping concurrent downstream checks at 5.
- **Source Ref:** [`KycCamelRoutes.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/camel/KycCamelRoutes.java#L9-L31)

### Q103. How does `AccountController.updateBalanceVersioned` prevent lost-update overwrites in concurrent edits?
**A:** `BankAccountEntity` declares `@Version private Long version`, and `updateBalanceVersioned` checks `expectedVersion`, throwing `OptimisticLockingFailureException` (mapped to HTTP `409 Conflict`) if stale.
- **Source Ref:** [`AccountDomain.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/domain/AccountDomain.java#L50-L56), [`AccountController.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java#L129-L137)

### Q104. How does `AccountController.uploadKycDocument` block disguised malicious uploads beyond relying on MIME headers?
**A:** `uploadKycDocument` reads the first 8 raw file bytes and checks exact magic signatures in `detectSafeMagicType` (`%PDF` for PDF, `0x89PNG` for PNG, `0xFFD8` for JPEG), throwing `IllegalArgumentException` (`400 Bad Request`) for spoofed extensions.
- **Source Ref:** [`AccountController.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/api/AccountController.java#L139-L159)

### Q105. How does `OnboardingSagaService.adjustBalanceSafely` protect concurrent wallet balance updates in POC 1?
**A:** It acquires a per-account `ReentrantLock` from `accountLocks.computeIfAbsent(accountId, ...)` outside `transactionTemplate.execute(...)` so lock release happens strictly *after* DB commit.
- **Source Ref:** [`OnboardingSagaService.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/service/OnboardingSagaService.java#L135-L148)

### Q106. What multi-protocol endpoints does POC 1 expose alongside REST?
**A:** `AccountGrpcServiceImpl` (`OnboardAccount`, `GetAccount`, `:9091`), `AccountGraphQlController` (`accounts`, `accountById`, `onboardCustomer`, `accountEvents`), and `ReactiveAccountKycService` (`WebClient` pre-check, ES `poc1-accounts`, `/reactive/stream` SSE).
- **Source Ref:** [`AccountGrpcServiceImpl.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/grpc/AccountGrpcServiceImpl.java#L13-L56), [`AccountGraphQlController.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/graphql/AccountGraphQlController.java#L20-L70), [`ReactiveAccountKycService.java`](poc-1-account-management/account-platform-service/src/main/java/com/banking/poc1/reactive/ReactiveAccountKycService.java#L28-L120)

### Q107. How does `Poc1AccountTest` verify KYC upload rejection, pagination, optimistic locking, and multi-protocol contracts?
**A:** `Poc1AccountTest` asserts valid PDF vs invalid `.exe` uploads returning `400`, `/accounts/page` pagination, `409 Conflict` on stale version, gRPC in-process calls, GraphQL mutations, and `StepVerifier` ES/reactive pipeline tests.
- **Source Ref:** [`Poc1AccountTest.java`](poc-1-account-management/account-platform-service/src/test/java/com/banking/poc1/Poc1AccountTest.java#L50-L240)

### Q108. What 7 steps and 4-stage monetary compensations form the POC 2 Payment Saga?
**A:** `PaymentSagaService` runs `INITIATE_PAYMENT -> VALIDATE_REQUEST -> RESERVE_FUNDS <-> releaseReservation -> DEBIT_SENDER <-> refundSender -> CREDIT_RECEIVER <-> reverseReceiverCredit -> UPDATE_LEDGER <-> postReversalLedger -> CONFIRM_PAYMENT`.
- **Source Ref:** [`PaymentSagaService.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/service/PaymentSagaService.java#L38-L55)

### Q109. How does `PaymentSagaService` avoid deadlocks when two simultaneous payments transfer money in opposite directions (`A->B` and `B->A`)?
**A:** Before reserving or reversing balances, `PaymentSagaService` orders `senderAccount` and `receiverAccount` lexicographically to acquire per-wallet `ReentrantLock` instances in deterministic order.
- **Source Ref:** [`PaymentSagaService.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/service/PaymentSagaService.java#L95-L210)

### Q110. How does POC 2 achieve dual-write consistency between ledger entries and asynchronous payment events?
**A:** Inside `@Transactional`, `updateLedger` writes both double-entry `LedgerEntry` rows and `PaymentOutboxEvent` (`status=PENDING`) in the same DB transaction; `relayPendingOutbox()` marks them `PUBLISHED` asynchronously.
- **Source Ref:** [`PaymentSagaService.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/service/PaymentSagaService.java#L165-L231), [`PaymentDomain.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/domain/PaymentDomain.java#L68-L100)

### Q111. Why does `WalletAccount` include `@Version` in `PaymentDomain`?
**A:** Optimistic locking protects wallet balances against stale updates from non-locked administrative updates or overlapping Hibernate sessions, complementing per-wallet `ReentrantLock`.
- **Source Ref:** [`PaymentDomain.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/domain/PaymentDomain.java#L18-L37)

### Q112. How does `ReactivePaymentClientAndStreamService` perform risk/FX pre-check quotes without blocking servlet threads?
**A:** `evaluatePreCheckWithWebClient` calls `WebClient` `POST /api/v1/fraud/reactive/evaluate` with `.timeout(Duration.ofMillis(250))`, `Retry.backoff(1, 15ms)`, and `poc2-fraud-precheck-cb` Resilience4j fallback (`WEBCLIENT_FALLBACK`).
- **Source Ref:** [`ReactivePaymentClientAndStreamService.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/reactive/ReactivePaymentClientAndStreamService.java#L50-L72)

### Q113. How does `PaymentGrpcServiceImpl` expose server-streaming gRPC payment statuses on `:9092`?
**A:** `InitiatePayment` executes `PaymentSagaService` synchronously on gRPC response observer, while `StreamPayments` subscribes to `Sinks.Many` `Flux` and pushes real-time `GrpcPaymentUpdate` frames onto `StreamObserver` until cancelled.
- **Source Ref:** [`PaymentGrpcServiceImpl.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/grpc/PaymentGrpcServiceImpl.java#L16-L62), [`payment_service.proto`](poc-2-payment-platform/payment-platform-service/src/main/proto/payment_service.proto#L1-L35)

### Q114. What steps compose POC 2's Spring Batch 6 `paymentReconciliationJob`?
**A:** `PaymentReconciliationBatchConfig` defines 3 sequential steps: (1) `paymentOutboxRelayStep` tasklet (`relayPendingOutbox`), (2) `paymentElasticIndexChunkStep` (chunk 5 `<PaymentOrder, ElasticBankingDocument>` -> Elasticsearch `poc2-payments` + SSE emit), and (3) `paymentAwsLambdaNotifyStep` tasklet invoking AWS Lambda.
- **Source Ref:** [`PaymentReconciliationBatchConfig.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/batch/PaymentReconciliationBatchConfig.java#L41-L150)

### Q115. Why is `paymentOrderBatchReader` annotated with `@StepScope` in `PaymentReconciliationBatchConfig`?
**A:** A singleton `ListItemReader` becomes permanently exhausted after its first job run (`read()` returns `null`). `@StepScope` instantiates a fresh `ListItemReader` per step execution so repeated `POST /api/v1/payments/batch/reconcile` runs work cleanly.
- **Source Ref:** [`PaymentReconciliationBatchConfig.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/batch/PaymentReconciliationBatchConfig.java#L55-L60)

### Q116. Why does `PaymentController` launch Spring Batch 6 jobs via `JobOperator` instead of legacy `JobLauncher`?
**A:** Spring Batch `6.1.0` consolidated job execution onto `org.springframework.batch.core.launch.JobOperator.start(Job, JobParameters)`, passing unique `run.id = System.nanoTime()` parameters per trigger.
- **Source Ref:** [`PaymentController.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/api/PaymentController.java#L112-L130)

### Q117. Why is `spring.batch.job.enabled=false` configured in POC 2 and POC 4 `application.yml`?
**A:** Setting `spring.batch.job.enabled=false` prevents Spring Boot from automatically executing reconciliation/clearing batch jobs during container boot, leaving execution to explicit REST API/scheduler triggers.
- **Source Ref:** [`application.yml`](poc-2-payment-platform/payment-platform-service/src/main/resources/application.yml#L17-L19), [`application.yml`](poc-4-settlement-platform/settlement-service/src/main/resources/application.yml#L17-L19)

### Q118. How does `Poc2AwsCloudService` protect AWS Lambda invocations inside AWS EC2 and local offline tests?
**A:** `invokePaymentReconciliationLambda` posts `POC2_PAYMENT_RECONCILIATION` JSON to `banking.poc2.aws.lambda-url` via `WebClient` (`250ms` timeout + `Retry.backoff`) inside Circuit Breaker `poc2-aws-lambda-cb`, returning `LAMBDA_CB_FALLBACK` when offline.
- **Source Ref:** [`Poc2AwsCloudService.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/cloud/Poc2AwsCloudService.java#L72-L131)

### Q119. What AWS EC2 metadata does `GET /api/v1/payments/cloud/status` expose?
**A:** `ec2DeploymentSnapshot()` returns `service`, `ec2DeployMode`, `region`, `instanceId`, resolved OS `hostname`, configured `lambdaEndpoint`, `elasticIndex`, and live `lambdaCircuitState`.
- **Source Ref:** [`Poc2AwsCloudService.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/cloud/Poc2AwsCloudService.java#L133-L144), [`PaymentController.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/api/PaymentController.java#L140-L144)

### Q120. How does `Poc2PaymentTest` verify Spring Batch, Elasticsearch indexing, AWS Lambda fallback, and EC2 cloud status end-to-end?
**A:** `verifiesSpringBatchElasticsearchLambdaAndEc2` seeds a wallet transfer, runs `paymentReconciliationJob` via `JobOperator`, asserts `COMPLETED` + ES `searchPayments` hit, stubs `ExchangeFunction` for live/fallback Lambda checks, and hits `/batch/reconcile` and `/cloud/status` via `MockMvc`.
- **Source Ref:** [`Poc2PaymentTest.java`](poc-2-payment-platform/payment-platform-service/src/test/java/com/banking/poc2/Poc2PaymentTest.java#L225-L270)

---

## Section 7 — POC 3 (Apache Camel 28 EIPs) & POC 4 (Narayana XA 2PC, Reconciliation & Batch 6) (Q121–Q140)

### Q121. How does POC 3 orchestrate partner integrations across both Saga state persistence and Apache Camel EIP routes?
**A:** `IntegrationSagaService` runs `RECEIVE -> TRANSFORM (Camel direct:partnerInbound) -> VALIDATE -> ROUTE -> DELIVER (compensation sets MANUAL_RECONCILE) -> CONFIRM`, marrying Saga audit/compensation with Camel protocol mediation.
- **Source Ref:** [`IntegrationSagaService.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/service/IntegrationSagaService.java#L27-L68)

### Q122. How does `EnterpriseEipRoutes` guarantee duplicate partner messages are processed only once?
**A:** Route 1 chains `.idempotentConsumer(header("messageId"), MemoryIdempotentRepository.memoryIdempotentRepository(1000))` right after `.wireTap("direct:auditTap")`, deduplicating repeated partner webhooks before transformation.
- **Source Ref:** [`EnterpriseEipRoutes.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/camel/EnterpriseEipRoutes.java#L49-L56)

### Q123. Which routing and transformation EIPs are showcased inside Route 1 (`direct:partnerInbound`) of `EnterpriseEipRoutes`?
**A:** Route 1 demonstrates `wireTap`, `idempotentConsumer`, `filter` (blocking `channel=BLOCKED`), `choice().when(header("format").isEqualTo("JSON"))`, `unmarshal().json`/`marshal().json`, `bean(TransformationBean)`, dynamic `.toD("direct:${header.targetRoute}")`, and `.process` XML validation.
- **Source Ref:** [`EnterpriseEipRoutes.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/camel/EnterpriseEipRoutes.java#L48-L76)

### Q124. How does Route 2 (`direct:batchPipeline`) combine error handling, splitting, enrichment, and parallel fan-out?
**A:** It wraps `direct:splitAndEnrich` (`split` + `AggregationStrategy` + `enrich`), `direct:multicastStep` (`multicast().parallelProcessing()`), and `direct:advancedRouting` (`recipientList`, `routingSlip`, `dynamicRouter`) inside `doTry / doCatch(Exception.class) -> direct:dlqSink / doFinally -> direct:finallySink`.
- **Source Ref:** [`EnterpriseEipRoutes.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/camel/EnterpriseEipRoutes.java#L78-L118)

### Q125. How does `EnterpriseEipRoutes` handle slow asynchronous bank feeds via polling?
**A:** `direct:pollEnrichDemo` pulls from `seda:externalBankFeed` with a `500ms` timeout using `.pollEnrich("seda:externalBankFeed", 500, ...)`, preserving the original exchange if the feed is empty.
- **Source Ref:** [`EnterpriseEipRoutes.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/camel/EnterpriseEipRoutes.java#L111-L113)

### Q126. Why does `IntegrationController` pair Camel synchronous EIP pipelines with `ReactivePartnerWebClientService`?
**A:** Synchronous legacy partner formats (XML/CSV) run cleanly through Camel `ProducerTemplate`, whereas modern REST/webhook partners dispatch non-blockingly via `WebClient` with `Retry`, `poc3-partner-cb` fallback, and `poc3-integrations` Elasticsearch indexing.
- **Source Ref:** [`IntegrationController.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/api/IntegrationController.java#L20-L68), [`ReactivePartnerWebClientService.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/reactive/ReactivePartnerWebClientService.java#L28-L119)

### Q127. What gRPC and GraphQL contracts expose POC 3 partner dispatching?
**A:** `IntegrationGrpcServiceImpl` (`DispatchPartnerMessage` on `:9093`) and `IntegrationGraphQlController` (mutations/queries/subscriptions defined in `integration_service.proto` & `schema.graphqls`), verified by `Poc3IntegrationTest`.
- **Source Ref:** [`IntegrationGrpcServiceImpl.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/grpc/IntegrationGrpcServiceImpl.java#L10-L39), [`IntegrationGraphQlController.java`](poc-3-integration-platform/integration-hub-service/src/main/java/com/banking/poc3/graphql/IntegrationGraphQlController.java#L1-L55)

### Q128. How does POC 4 directly compare XA 2PC, Saga, and Transactional Outbox consistency trade-offs?
**A:** `SettlementSagaService.architectureComparison()` exposes a structured matrix comparing `XA_2PC` (Strong ACID / lower availability due to locks), `SAGA` (Eventual + Compensation / high availability), and `OUTBOX` (Atomic DB + At-least-once event / high availability).
- **Source Ref:** [`SettlementSagaService.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/service/SettlementSagaService.java#L116-L122)

### Q129. How does `TwoPhaseCommitCoordinator` implement genuine XA Two-Phase Commit across two databases?
**A:** Using Narayana `TransactionManager.transactionManager()`, it calls `tm.begin()`, retrieves `XAConnection`/`XAResource` from two separate H2 XA datasources (`xa_settlement` & `xa_ledger`), calls `tx.enlistResource(...)`, inserts into both, calls `tx.delistResource(..., TMSUCCESS)`, and runs `tm.commit()`.
- **Source Ref:** [`TwoPhaseCommitCoordinator.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/xa/TwoPhaseCommitCoordinator.java#L52-L98)

### Q130. What happens in `TwoPhaseCommitCoordinator` if Resource 2 fails after Resource 1 has already executed its SQL INSERT?
**A:** The catch block checks `tm.getStatus()` (`STATUS_ACTIVE` or `STATUS_MARKED_ROLLBACK`) and invokes `tm.rollback()`, atomically rolling back Resource 1's prepared branch so neither database retains partial data.
- **Source Ref:** [`TwoPhaseCommitCoordinator.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/xa/TwoPhaseCommitCoordinator.java#L75-L96)

### Q131. How does `SettlementSagaService` compensate when final reconciliation fails (`failReconcile=true`)?
**A:** On `RECONCILE` terminal failure, `SagaOrchestrator` invokes `compensateLedger` (`ledgerRepo.deleteById`) followed by `compensateReservation` (marking `SettlementRecord` state `COMPENSATED`), leaving ledger net zero.
- **Source Ref:** [`SettlementSagaService.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/service/SettlementSagaService.java#L37-L101)

### Q132. How does `SettlementSagaService.runFinancialReconciliation` audit ledger integrity?
**A:** It sums all `SETTLED` `SettlementRecord.amount` values vs all `SettlementLedgerEntry.postedAmount` values using `BigDecimal::add` streams and checks `settled.compareTo(ledger) == 0` (`balanced=true`).
- **Source Ref:** [`SettlementSagaService.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/service/SettlementSagaService.java#L105-L114)

### Q133. How does `Poc4SettlementTest` validate Narayana 2PC, Saga crash recovery, and multi-protocol clearing notifications?
**A:** It asserts XA commit/rollback across dual H2 XA DBs, idempotency & compensation on `SET-2`, manual crash injection (`IN_PROGRESS` at step 3) recovered via `recoverInterruptedSagas`, plus in-process gRPC, GraphQL, and `StepVerifier` WebClient fallback.
- **Source Ref:** [`Poc4SettlementTest.java`](poc-4-settlement-platform/settlement-service/src/test/java/com/banking/poc4/Poc4SettlementTest.java#L75-L170)

### Q134. What 2-step Spring Batch 6 pipeline executes inside POC 4's `settlementClearingJob`?
**A:** `SettlementClearingBatchConfig` runs `settlementElasticIndexChunkStep` (`@StepScope` `ListItemReader<SettlementRecord>` -> `ElasticBankingDocument` -> Elasticsearch `poc4-settlements` + SSE emit) followed by `settlementReconcileAndLambdaStep`.
- **Source Ref:** [`SettlementClearingBatchConfig.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/batch/SettlementClearingBatchConfig.java#L36-L127)

### Q135. What metrics does `settlementReconcileAndLambdaStep` record onto the Batch `JobExecution` context?
**A:** After running `settlementSagaService.runFinancialReconciliation()` and invoking `cloudService.invokeSettlementClearingLambda`, it stores `indexedSettlementsCount`, `reconciliationBalanced`, `totalSettled`, `lambdaStatus`, and `lambdaRequestId` into `JobExecution.getExecutionContext()`.
- **Source Ref:** [`SettlementClearingBatchConfig.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/batch/SettlementClearingBatchConfig.java#L92-L117)

### Q136. How do operators trigger POC 4 batch clearing, manual Lambda notifications, and EC2 cloud diagnostics via REST?
**A:** `SettlementController` exposes `POST /api/v1/settlements/batch/clearing`, `POST /api/v1/settlements/lambda/clearing`, and `GET /api/v1/settlements/cloud/status` guarded by `@PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")`.
- **Source Ref:** [`SettlementController.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/api/SettlementController.java#L98-L133)

### Q137. How does `Poc4AwsCloudService` prevent clearing-house Lambda outages from hanging Batch jobs or API threads?
**A:** It wraps `lambdaWebClient.post()` inside `.timeout(250ms)` + `Retry.backoff(1, 15ms)` + Circuit Breaker `poc4-aws-lambda-cb`, returning `LAMBDA_CB_FALLBACK` immediately when the endpoint is unavailable.
- **Source Ref:** [`Poc4AwsCloudService.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/cloud/Poc4AwsCloudService.java#L72-L131)

### Q138. Why does `SettlementController.settle` emit to `ReactiveSettlementNotifierService` after `sagaService.settle`?
**A:** Synchronous REST and GraphQL settlement mutations push a `SettlementStreamEvent` into `Sinks.Many` so any connected React `EventSource` SSE or GraphQL Subscription receives real-time clearing updates.
- **Source Ref:** [`SettlementController.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/api/SettlementController.java#L65-L71), [`ReactiveSettlementNotifierService.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/reactive/ReactiveSettlementNotifierService.java#L109-L120)

### Q139. Why did `SettlementRecord` in `SettlementDomain` adopt `@Version` optimistic locking?
**A:** Because batch clearing, reconciliation, and compensation updates can overlap concurrently on `poc4_settlements`, `@Version` detects lost updates and triggers clean `409 Conflict` handling.
- **Source Ref:** [`SettlementDomain.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/domain/SettlementDomain.java#L16-L35)

### Q140. How do `SettlementGrpcServiceImpl` and `SettlementGraphQlController` map clearing operations onto `:9094` and `/graphql`?
**A:** `SettlementGrpcServiceImpl` handles `ExecuteSettlement` + `GetReconciliation` protobuf RPCs, while `SettlementGraphQlController` provides `settlements`, `reconciliationReport`, `settleBatch`, and `settlementEvents` subscription.
- **Source Ref:** [`SettlementGrpcServiceImpl.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/grpc/SettlementGrpcServiceImpl.java#L14-L50), [`SettlementGraphQlController.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/graphql/SettlementGraphQlController.java#L20-L67)

---

## Section 8 — POC 5 (Kafka Streams & Reactive WebFlux Netty Fraud) & POC 6 (ITSM & AIOps) (Q141–Q160)

### Q141. How does `FraudStreamsTopology` enrich incoming Kafka transactions with customer baseline risk profiles?
**A:** It builds a materialized `KTable` (`risk-profile-store`) from `customer-risk-profiles` and performs a `leftJoin` on `fraud-transactions-in` (`KStream`), appending `|TIER=<HIGH|NORMAL>` without external DB lookups per event.
- **Source Ref:** [`FraudStreamsTopology.java`](poc-5-fraud-engine/fraud-engine-service/src/main/java/com/banking/poc5/streams/FraudStreamsTopology.java#L27-L44)

### Q142. Why does `FraudStreamsTopology` use `TimeWindows.ofSizeAndGrace(Duration.ofSeconds(60), Duration.ofSeconds(10))`?
**A:** It detects high-velocity fraud (`count >= 3` events per account within 60-second tumbling windows) while accepting up to 10 seconds of late-arriving/out-of-order Kafka messages before closing window state (`tx-velocity-window-store`).
- **Source Ref:** [`FraudStreamsTopology.java`](poc-5-fraud-engine/fraud-engine-service/src/main/java/com/banking/poc5/streams/FraudStreamsTopology.java#L45-L60)

### Q143. How does `FraudReviewSagaService` execute parallel rule scoring inside the `SCORE` step?
**A:** It opens an `Executors.newVirtualThreadPerTaskExecutor()` scope, launches 3 parallel `CompletableFuture.runAsync` scoring rules accumulating into `AtomicInteger`, coordinates via `CountDownLatch(3)` + `CompletableFuture.allOf`, and saves `riskScore`.
- **Source Ref:** [`FraudReviewSagaService.java`](poc-5-fraud-engine/fraud-engine-service/src/main/java/com/banking/poc5/service/FraudReviewSagaService.java#L49-L63)

### Q144. How does POC 5 handle false-positive fraud holds when an analyst rejects a fraud alert?
**A:** In `FraudReviewSagaService`, returning `terminalFailure` on `REVIEW` (`analystRejected=true`) rolls back the prior `HOLD` step's compensation handler (`ctx.attributes().put("accountHeld", false)`), automatically releasing the account hold.
- **Source Ref:** [`FraudReviewSagaService.java`](poc-5-fraud-engine/fraud-engine-service/src/main/java/com/banking/poc5/service/FraudReviewSagaService.java#L33-L43)

### Q145. How are Kafka Streams topology tests executed in `Poc5FraudTest` without needing a live Kafka broker?
**A:** `Poc5FraudTest` uses Kafka's `TopologyTestDriver` feeding `TestInputTopic` messages into `FraudStreamsTopology.buildTopology()` and asserting `HIGH_VELOCITY_ALERT` output records deterministically in-memory.
- **Source Ref:** [`Poc5FraudTest.java`](poc-5-fraud-engine/fraud-engine-service/src/test/java/com/banking/poc5/Poc5FraudTest.java#L50-L150)

### Q146. How does `fraud-reactive-stream-service` (`:8088`) differ runtime-wise from `fraud-engine-service` (`:8086`)?
**A:** `fraud-reactive-stream-service` omits `spring-boot-starter-webmvc` and JPA entirely, running purely on Netty (`spring-boot-starter-webflux` + `ReactiveStringRedisTemplate`) for non-blocking scoring & SSE streaming.
- **Source Ref:** [`pom.xml`](poc-5-fraud-engine/fraud-reactive-stream-service/pom.xml#L1-L36), [`Poc5ReactiveApplication.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/Poc5ReactiveApplication.java#L1-L11)

### Q147. How does `ReactiveFraudScoringService.evaluateTransaction` combine 4 independent signals concurrently using `Mono.zip`?
**A:** It runs `amountRisk`, `geoRisk`, `redisVelocityRisk` (`reactiveRedis` `120ms` timeout + retry + `onErrorReturn(10)`), and `sanctionWebClientRisk` (protected by `poc5-reactive-sanctions-cb`) in parallel, summing via `Mono.zip` (score `>= 75` -> `"HOLD_HIGH_RISK"`).
- **Source Ref:** [`ReactiveFraudScoringService.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/service/ReactiveFraudScoringService.java#L75-L123)

### Q148. How does `ReactiveFraudScoringService` index scored alerts into Elasticsearch while persisting them reactively?
**A:** Inside `.flatMap(tuple -> ...)`, it emits onto `alertSink` (`Sinks.Many`), constructs an `ElasticBankingDocument` (`poc5-reactive-alerts`), and chains `elasticSearchService.indexDocument(...).then(fluxRepository.saveMono(event))`.
- **Source Ref:** [`ReactiveFraudScoringService.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/service/ReactiveFraudScoringService.java#L114-L122)

### Q149. How does POC 5 Reactive expose functional WebFlux routing alongside annotated `@RestController` endpoints?
**A:** `ReactiveSecurityAndRouterConfig.reactiveFraudRouter` exposes `GET /api/v1/fraud/reactive/health-router` via `RouterFunctions.route()` returning `ServerResponse.ok()` with live `subscriberCount()`.
- **Source Ref:** [`ReactiveSecurityAndRouterConfig.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/config/ReactiveSecurityAndRouterConfig.java#L44-L55)

### Q150. How does `ReactiveFraudFluxRepository` implement `FluxRepository` without any JDBC dependency?
**A:** Operating inside the non-blocking Netty module, `ReactiveFraudFluxRepository` stores `FraudAlertEvent` entries in a `ConcurrentHashMap` and returns non-blocking `Mono`/`Flux` streams directly.
- **Source Ref:** [`ReactiveFraudFluxRepository.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/repo/ReactiveFraudFluxRepository.java#L14-L45)

### Q151. How does `ReactiveFraudScoringService` handle slow downstream subscribers on `/alerts/stream` without crashing producers?
**A:** It initializes `Sinks.many().multicast().onBackpressureBuffer(256, false)`, buffering up to 256 events per subscriber without blocking the Netty scoring thread.
- **Source Ref:** [`ReactiveFraudScoringService.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/main/java/com/banking/poc5/reactive/service/ReactiveFraudScoringService.java#L49-L51)

### Q152. How does `Poc5ReactiveFraudTest` verify `RouterFunction`, `Mono.zip` fallback on Redis/sanctions errors, and custom backpressure?
**A:** It mocks `ReactiveStringRedisTemplate` failure to assert resilient scoring fallback (`HOLD_HIGH_RISK`), hits `/health-router` via `WebTestClient`, and exercises `executeReactiveOperatorsPipeline` via `StepVerifier`.
- **Source Ref:** [`Poc5ReactiveFraudTest.java`](poc-5-fraud-engine/fraud-reactive-stream-service/src/test/java/com/banking/poc5/reactive/Poc5ReactiveFraudTest.java#L29-L98)

### Q153. How does POC 5 (`fraud-engine-service`) connect its Saga controller to the reactive engine (`:8088`)?
**A:** `ReactiveFraudBridgeService` invokes `WebClient` with `poc5-reactive-bridge-cb` circuit breaker, bridges `FraudFluxRepository` (`JpaFluxRepository`) with `ReactiveOperatorsSupport`, and indexes `poc5-fraud-cases` into Elasticsearch.
- **Source Ref:** [`ReactiveFraudBridgeService.java`](poc-5-fraud-engine/fraud-engine-service/src/main/java/com/banking/poc5/reactive/ReactiveFraudBridgeService.java#L28-L122), [`FraudController.java`](poc-5-fraud-engine/fraud-engine-service/src/main/java/com/banking/poc5/api/FraudController.java#L22-L73)

### Q154. How does POC 6 (`IncidentAutomationSagaService`) stop alert storms from creating duplicate ServiceNow tickets?
**A:** `handleAlert` passes `alertFingerprint` directly as the Saga `idempotencyKey` to `orchestrator.startOrGet`, ensuring repeated monitoring alerts hit the existing `SagaInstance` instead of creating duplicate tickets.
- **Source Ref:** [`IncidentAutomationSagaService.java`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/service/IncidentAutomationSagaService.java#L47-L53)

### Q155. How does POC 6 automatically classify incident severity and pick an on-call remediation team?
**A:** `classify` marks `HTTP_500` or `DB_POOL_EXHAUSTION` signals as `Severity.P1_CRITICAL` (else `P2_HIGH`), and `assignTeam` routes `P1_CRITICAL` to `"SRE_ONCALL_TIER1"` and others to `"PLATFORM_OPS_TIER2"`.
- **Source Ref:** [`IncidentAutomationSagaService.java`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/service/IncidentAutomationSagaService.java#L55-L99)

### Q156. How does `ServiceNowIntegrationRoutes` integrate with `IncidentAutomationSagaService` during `CREATE_INCIDENT`?
**A:** `createIncident` invokes Camel `direct:createServiceNowIncident` with `alertFingerprint` header; `ServiceNowIntegrationRoutes` uses `idempotentConsumer` + generates/returns a `ServiceNowSysId` (`SN-...`) persisted on `IncidentTicket`.
- **Source Ref:** [`IncidentAutomationSagaService.java`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/service/IncidentAutomationSagaService.java#L64-L77), [`ServiceNowIntegrationRoutes.java`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/camel/ServiceNowIntegrationRoutes.java#L10-L24)

### Q157. What happens when auto-remediation health verification fails (`failVerification=true`) in POC 6?
**A:** `verifyRecovery` returns `StepResult.terminalFailure("Health probe still returning 500")`, triggering `CREATE_INCIDENT`'s compensation handler `escalateManual`, which updates `IncidentStatus` to `ESCALATED_MANUAL`.
- **Source Ref:** [`IncidentAutomationSagaService.java`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/service/IncidentAutomationSagaService.java#L79-L115)

### Q158. How does POC 6 alert on-call engineers via PagerDuty without blocking the ITSM Saga?
**A:** `ReactiveItsmNotifierService.notifyPagerDutyWithWebClient` dispatches non-blocking `WebClient` webhooks inside Resilience4j Circuit Breaker `poc6-pagerduty-cb` with `Retry.backoff`, falling back cleanly on PagerDuty downtime.
- **Source Ref:** [`ReactiveItsmNotifierService.java`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/reactive/ReactiveItsmNotifierService.java#L54-L72)

### Q159. What gRPC, GraphQL, and Elasticsearch capabilities are verified in `Poc6ItsmTest`?
**A:** `Poc6ItsmTest` tests alert deduplication, `ESCALATED_MANUAL` rollback on health probe failure, gRPC `TriggerIncident` (`:9096`), GraphQL `handleAlert`, `IncidentFluxRepository` backpressure, and Elasticsearch `poc6-incidents` search.
- **Source Ref:** [`Poc6ItsmTest.java`](poc-6-itsm-automation/itsm-automation-service/src/test/java/com/banking/poc6/Poc6ItsmTest.java#L42-L144), [`ItsmGrpcServiceImpl.java`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/grpc/ItsmGrpcServiceImpl.java#L12-L51)

### Q160. Why does `IncidentTicket` carry `@Version` alongside `idempotencyKey`?
**A:** Multiple responders (auto-recovery vs human operator) might update status/team simultaneously; `@Version` enforces optimistic concurrency control (`409 Conflict` if stale) on `poc6_incidents`.
- **Source Ref:** [`ItsmDomain.java`](poc-6-itsm-automation/itsm-automation-service/src/main/java/com/banking/poc6/domain/ItsmDomain.java#L16-L49)

---

## Section 9 — Shared Messaging (`kafka-common`, `camel-common`), React 19 Hooks (`shared-kit`) & Zustand 5 (Q161–Q180)

### Q161. What metadata fields are standardized across every Kafka domain event via `BankingKafkaEnvelope`?
**A:** `BankingKafkaEnvelope` is an immutable record storing `eventId` (UUID), `eventType`, `aggregateId`, `correlationId`, `payloadJson`, `occurredAt` (`Instant`), and `schemaVersion` (`"1.0"`).
- **Source Ref:** [`BankingKafkaEnvelope.java`](shared-platform/messaging/kafka-common/src/main/java/com/banking/platform/messaging/kafka/BankingKafkaEnvelope.java#L6-L25)

### Q162. How does `LettuceOperationsFacade` expose all three Lettuce Redis execution models in one class?
**A:** Built over a single multiplexed `StatefulRedisConnection`, it exposes `.sync()` (`RedisCommands`), `.async()` (`RedisAsyncCommands`), and `.reactive()` (`RedisReactiveCommands`), plus `tryAcquireLock`/`releaseLock` via Lua `SET NX PX`/`DEL` scripts.
- **Source Ref:** [`LettuceOperationsFacade.java`](shared-platform/messaging/kafka-common/src/main/java/com/banking/platform/messaging/kafka/LettuceOperationsFacade.java#L21-L76)

### Q163. How does `LettuceOperationsFacade.releaseLock` guarantee a microservice never deletes another owner's distributed lock?
**A:** Instead of calling raw `DEL lockKey`, it evaluates an atomic Redis Lua script (`if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end`) comparing `ownerToken`.
- **Source Ref:** [`LettuceOperationsFacade.java`](shared-platform/messaging/kafka-common/src/main/java/com/banking/platform/messaging/kafka/LettuceOperationsFacade.java#L55-L59)

### Q164. How does `LettuceOperationsFacade` support Redis Streams and Pub/Sub?
**A:** `appendStreamEvent` executes `XADD` (`sync().xadd(...)`), `readStreamFromStart` reads from offset `0` via `XREAD`, and `publish` broadcasts onto Redis Pub/Sub channels.
- **Source Ref:** [`LettuceOperationsFacade.java`](shared-platform/messaging/kafka-common/src/main/java/com/banking/platform/messaging/kafka/LettuceOperationsFacade.java#L60-L71)

### Q165. What shared Camel error-handling policy do POC 1 and POC 6 inherit by extending `BaseEnterpriseRouteBuilder`?
**A:** `configureGlobalErrorHandling()` installs a `deadLetterChannel("log:camel-dlq?level=ERROR")` with `maximumRedeliveries(2)` and `redeliveryDelay(50)` so transient Camel route failures retry cleanly before DLQ logging.
- **Source Ref:** [`BaseEnterpriseRouteBuilder.java`](shared-platform/messaging/camel-common/src/main/java/com/banking/platform/messaging/camel/BaseEnterpriseRouteBuilder.java#L6-L15)

### Q166. Why was the frontend stack built cleanly in pure React 19 `.jsx`/`.js` rather than TypeScript?
**A:** Using pure `.js`/`.jsx` eliminates TypeScript compilation overhead, keeps all 6 POC dashboards concise and immediately inspectable via Node `--check` + Vite 6 ESBuild, and highlights native React 19 Hooks directly.
- **Source Ref:** [`package.json`](shared-platform/frontend/shared-kit/package.json#L1-L15), [`verify-all.ps1`](verify-all.ps1#L16-L20)

### Q167. How does `BankingShell.jsx` prevent an uncaught exception in one POC widget from blank-screening the entire portal?
**A:** `BankingShell` wraps `<React.Suspense>` + `{children}` inside `BankingErrorBoundary` (`getDerivedStateFromError`, `componentDidCatch`), rendering a safe retry alert card on render crash while keeping header/docs chrome intact.
- **Source Ref:** [`BankingShell.jsx`](shared-platform/frontend/shared-kit/src/BankingShell.jsx#L5-L99)

### Q168. Why does `BankingShell.jsx` sanitize `docsUrl` through `sanitizeSafeUrl` before setting `<a href>`?
**A:** Rendering unvalidated external URLs risks `javascript:` or `data:` XSS execution; `sanitizeSafeUrl` parses with `new URL(...)`, allows only `http:`/`https:`, and otherwise returns `'#'`.
- **Source Ref:** [`hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js#L38-L46), [`BankingShell.jsx`](shared-platform/frontend/shared-kit/src/BankingShell.jsx#L57-L85)

### Q169. How does `refreshAccessTokenSingleFlight` eliminate concurrent `/token/refresh` storms when 5 dashboard calls get HTTP `401` simultaneously?
**A:** It stores a module-level `inflightRefreshPromise`; all 5 callers share that single in-flight `Promise`, and `finally` resets it to `null` once resolved, preventing token-rotation race revocations.
- **Source Ref:** [`hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js#L25-L36), [`hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js#L95-L112)

### Q170. How does `useApi(url)` cancel stale HTTP responses on fast navigation or component unmount?
**A:** `useApi` creates a fresh `AbortController` per `execute()` call, passes `signal: controller.signal` into `fetch`, ignores `AbortError`, and aborts any prior controller in both `execute()` and `useEffect` cleanup.
- **Source Ref:** [`hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js#L116-L150)

### Q171. How are all 16 reusable banking hooks structured in `shared-kit/src/hooks.js`?
**A:** It exports Auth/Security (`useAuth`, `useJwt`, `useOAuth2`, `usePermissions`), Transport (`useAxiosInterceptor`, `useApi`, `useWebSocket`, `useKafkaEvents`), Domain (`useAccount`, `useTransaction`, `useSagaStatus`, `useIncident`, `useFraudAlerts`), and UI (`useDebounce`, `usePagination`, `useBankingThemeStyle`).
- **Source Ref:** [`hooks.js`](shared-platform/frontend/shared-kit/src/hooks.js#L48-L234)

### Q172. How does `stores.js` demonstrate all 6 Zustand 5 middlewares across shared client state?
**A:** `useAuthStore` combines `devtools(persist(subscribeWithSelector(...)))` synced to `localStorage`; `useSagaStore` composes `immer` + `combine`; `useAuditEventStore` uses `redux(auditReducer, initialAuditState)` for Redux-style event dispatch.
- **Source Ref:** [`stores.js`](shared-platform/frontend/shared-kit/src/stores.js#L6-L65)

### Q173. Which React 19 hooks drive POC 1's KYC onboarding panel (`poc-1-account-management/frontend`)?
**A:** POC 1 uses `useActionState` (form pending + submission state), `useId` (accessible labels), `forwardRef` + `useImperativeHandle` (parent imperative `focusNotes()`), `useLayoutEffect` (card width measurement), `useReducer`, and `useCallback`.
- **Source Ref:** [`App.jsx`](poc-1-account-management/frontend/src/App.jsx#L1-L95)

### Q174. How does POC 2's payment UI achieve instant UI feedback while waiting on the backend Saga + SSE feed?
**A:** POC 2 combines `useOptimistic` (optimistic payment row before commit), `useActionState`, `useTransition`, `useSyncExternalStore` (live ticker subscription), `useEffectEvent` (non-retriggering heartbeat handler), and `EventSource('/api/v1/payments/reactive/stream')`.
- **Source Ref:** [`App.jsx`](poc-2-payment-platform/frontend/src/App.jsx#L1-L102)

### Q175. How does POC 3's UI inspect partner XML/JSON payloads imperatively and listen to Camel/WebClient dispatch events?
**A:** It exposes a `validate()` handle via `forwardRef` + `useImperativeHandle` on `XmlPayloadInspector` and subscribes to `/api/v1/integration/reactive/stream` with `EventSource` inside `useEffect`.
- **Source Ref:** [`App.jsx`](poc-3-integration-platform/frontend/src/App.jsx#L1-L58)

### Q176. How does POC 4's UI switch cleanly between `XA_2PC`, `SAGA`, and `OUTBOX` consistency modes?
**A:** It manages the selected distributed mode with `useReducer(modeReducer, 'SAGA')`, marks batch initiation non-blocking with `useTransition`, and renders immediate optimistic batches with `useOptimistic`.
- **Source Ref:** [`App.jsx`](poc-4-settlement-platform/frontend/src/App.jsx#L1-L34)

### Q177. How does POC 5's fraud dashboard stay responsive when users type quickly across high-volume fraud alert lists?
**A:** It pairs React 19 `useDeferredValue(query)` (prioritizing typing responsiveness over list filtering) with custom `useDebounce(query, 150)`, `useMemo` filtering, `useEffectEvent`, and live `EventSource('/api/v1/fraud/reactive/stream')`.
- **Source Ref:** [`App.jsx`](poc-5-fraud-engine/frontend/src/App.jsx#L1-L50)

### Q178. How does POC 6's ITSM UI measure timeline height safely before paint and subscribe to external alert stores?
**A:** It reads external incident arrays via `useSyncExternalStore`, measures DOM box height pre-paint with `useLayoutEffect` (`getBoundingClientRect`), and safely logs count changes inside `useEffectEvent`.
- **Source Ref:** [`App.jsx`](poc-6-itsm-automation/frontend/src/App.jsx#L1-L47)

### Q179. How do Vite configs enable standalone local dev (`:3001–:3006`) without CORS issues?
**A:** Each POC's `vite.config.js` binds its dedicated dev port (`3001`–`3006`) and configures `proxy` or hits Gateway `:8080` covered by Gateway `globalcors`.
- **Source Ref:** [`vite.config.js`](poc-1-account-management/frontend/vite.config.js#L1-L11), [`vite.config.js`](poc-2-payment-platform/frontend/vite.config.js#L1-L11)

### Q180. How are all 6 React UIs lazy-loaded or code-split without hurting initial bundle startup?
**A:** `main.jsx` bootstraps cleanly against `BankingShell` (wrapped in `<React.Suspense>`), and Vite splits `@banking/shared-kit` + React vendor chunks for fast cached browser loads.
- **Source Ref:** [`BankingShell.jsx`](shared-platform/frontend/shared-kit/src/BankingShell.jsx#L85-L96), [`main.jsx`](poc-1-account-management/frontend/src/main.jsx#L1-L9)

---

## Section 10 — Infrastructure: Docker, Compose, Kubernetes, Helm, Istio Mesh, AWS EC2 & AWS Lambda (Q181–Q200)

### Q181. How does `Dockerfile.service` build any microservice image securely and consistently?
**A:** It uses a multi-stage build: Stage 1 (`eclipse-temurin:21-jdk-alpine`) runs `mvn -pl ${MODULE_PATH} -am package -DskipTests`; Stage 2 (`eclipse-temurin:21-jre-alpine`) runs as non-root `USER banking` with `wget` `HEALTHCHECK` and Generational ZGC (`-XX:+UseZGC -XX:+ZGenerational`).
- **Source Ref:** [`Dockerfile.service`](infrastructure/docker/Dockerfile.service#L1-L18)

### Q182. Why does the suite enable Generational ZGC (`-XX:+UseZGC -XX:+ZGenerational`) in `Dockerfile.service`?
**A:** Real-time payment, WebFlux Netty, and Kafka Streams workloads require sub-millisecond GC pause times under heavy short-lived allocations without sacrificing throughput.
- **Source Ref:** [`Dockerfile.service`](infrastructure/docker/Dockerfile.service#L18)

### Q183. What `.dockerignore` exclusions prevent slow Docker build contexts when building all 7 service images?
**A:** `.dockerignore` excludes local `.git`, Maven `target/`, `node_modules/`, Vite `dist/`, IDE files, and H2/Narayana local stores so Docker sends only clean source files to the build daemon.
- **Source Ref:** [`.dockerignore`](.dockerignore#L1-L8)

### Q184. How does `docker-compose.services.yml` wire all 7 Java microservices and backing services together?
**A:** It builds every microservice from `infrastructure/docker/Dockerfile.service` with its `MODULE_PATH`, exposes HTTP (`8080–8088`) and gRPC (`9091–9096`) ports, and injects Postgres/Kafka/Redis/Keycloak/Elasticsearch/AWS Lambda environment variables.
- **Source Ref:** [`docker-compose.services.yml`](infrastructure/compose/docker-compose.services.yml#L1-L98)

### Q185. How do Kubernetes namespaces isolate POC workloads while automatically attaching Envoy sidecars?
**A:** `namespaces-and-storage.yaml` creates namespaces `poc-1` through `poc-6`, each labeled `istio-injection: enabled`, plus a `10Gi` `PersistentVolumeClaim` (`banking-postgres-pvc`).
- **Source Ref:** [`namespaces-and-storage.yaml`](infrastructure/kubernetes/namespaces-and-storage.yaml#L1-L52)

### Q186. How does one reusable Helm chart (`infrastructure/helm/banking-service`) deploy all 7 services?
**A:** Templates (`deployment.yaml`, `service.yaml`, `hpa.yaml`, `configmap.yaml`, `secret.yaml`) parameterize `serviceName`, `namespace`, `port`, env vars, and autoscaling using per-POC override files `values-poc1.yaml`..`values-poc6.yaml` and `values-poc5-reactive.yaml`.
- **Source Ref:** [`Chart.yaml`](infrastructure/helm/banking-service/Chart.yaml#L1-L6), [`deployment.yaml`](infrastructure/helm/banking-service/templates/deployment.yaml#L1-L41), [`values-poc2.yaml`](infrastructure/helm/banking-service/values-poc2.yaml#L1-L9)

### Q187. How do Kubernetes probes avoid routing traffic to booting Spring Boot / gRPC pods prematurely?
**A:** `deployment.yaml` configures `readinessProbe` (`/actuator/health/readiness`, `initialDelaySeconds: 15`) and `livenessProbe` (`/actuator/health/liveness`, `initialDelaySeconds: 30`) on `containerPort`.
- **Source Ref:** [`deployment.yaml`](infrastructure/helm/banking-service/templates/deployment.yaml#L32-L41)

### Q188. How is horizontal pod autoscaling configured for traffic spikes across POCs?
**A:** When `autoscaling.enabled` is true, `hpa.yaml` renders an `autoscaling/v2` `HorizontalPodAutoscaler` scaling between `minReplicas` and `maxReplicas` based on CPU `averageUtilization`.
- **Source Ref:** [`hpa.yaml`](infrastructure/helm/banking-service/templates/hpa.yaml#L1-L21)

### Q189. How can operators apply namespaces, Istio policies, and Helm releases for POC 1–6 in a single step?
**A:** `scripts/deploy-helm-all.ps1` applies `namespaces-and-storage.yaml`, installs Istio `banking-mesh-policies.yaml` & `poc2-to-poc6-mesh.yaml`, and loops `helm upgrade --install` across all POC values files.
- **Source Ref:** [`deploy-helm-all.ps1`](scripts/deploy-helm-all.ps1#L1-L11)

### Q190. How does Istio implement Canary deployments and chaos fault injection on `account-service`?
**A:** `banking-mesh-policies.yaml` splits normal HTTP traffic `90%` to subset `v1` and `10%` to `v2` (with 3 retries at `2s` `perTryTimeout`), while matching header `x-chaos-fault: abort-500` to inject 100% HTTP `500` chaos faults.
- **Source Ref:** [`banking-mesh-policies.yaml`](infrastructure/istio/banking-mesh-policies.yaml#L48-L82)

### Q191. How does Istio's `DestinationRule` protect downstream pods from cascading overload?
**A:** `account-service-dr` bounds TCP `maxConnections: 100`, `http1MaxPendingRequests: 50`, and enables `outlierDetection` ejecting pods for `30s` after 5 consecutive `5xx` errors (`poc2-to-poc6-mesh.yaml` extends policies across POC 2–6).
- **Source Ref:** [`banking-mesh-policies.yaml`](infrastructure/istio/banking-mesh-policies.yaml#L83-L106), [`poc2-to-poc6-mesh.yaml`](infrastructure/istio/poc2-to-poc6-mesh.yaml#L1-L50)

### Q192. How does Terraform provision the AWS EC2 runtime host (`infrastructure/aws-ec2/terraform/main.tf`)?
**A:** It selects Amazon Linux 2023 (`aws_ami.al2023`), creates `banking_ec2_sg` opening ports `22`, `80`, `8080–8088`, and `3000–3006`, provisions a `40 GB gp3` EBS volume (`t3.xlarge` default), and executes `user-data-ec2.sh`.
- **Source Ref:** [`main.tf`](infrastructure/aws-ec2/terraform/main.tf#L1-L81), [`variables.tf`](infrastructure/aws-ec2/terraform/variables.tf#L1-L19)

### Q193. Why does `user-data-ec2.sh` allocate a 4 GB swap file on the EC2 host before running Docker Compose?
**A:** Running all 7 Java 21 Spring Boot services + Kafka + Keycloak + Postgres + Elasticsearch + Prometheus/Tempo/Grafana concurrently can spike RAM during initial Maven/Docker builds; 4 GB `/swapfile` prevents OOM-killer crashes.
- **Source Ref:** [`user-data-ec2.sh`](infrastructure/aws-ec2/user-data-ec2.sh#L1-L40)

### Q194. How can developers deploy updates cleanly to an existing EC2 VM over SSH?
**A:** `deploy-ec2.ps1` (Windows) and `deploy-ec2.sh` (Linux/macOS) sync the suite, build React UIs + services remotely, and bring up `docker-compose.yml`, `docker-compose.services.yml`, and `docker-compose.ec2.yml` behind `ec2-nginx`.
- **Source Ref:** [`deploy-ec2.ps1`](infrastructure/aws-ec2/deploy-ec2.ps1#L1-L9), [`deploy-ec2.sh`](infrastructure/aws-ec2/deploy-ec2.sh#L1-L32)

### Q195. How does `docker-compose.ec2.yml` adapt local services for cloud EC2 execution?
**A:** It sets `restart: unless-stopped`, injects `BANKING_ELASTICSEARCH_URI=http://elasticsearch:9200`, routes POC 3–6 to PostgreSQL instead of in-memory H2, passes AWS Lambda URLs to POC 2 & POC 4, and boots `ec2-nginx` on port 80.
- **Source Ref:** [`docker-compose.ec2.yml`](infrastructure/aws-ec2/docker-compose.ec2.yml#L1-L108)

### Q196. What does the shared `infrastructure/aws-lambda` Maven module implement?
**A:** `banking-aws-lambda` implements AWS Lambda Java 21 `BankingLambdaHandler` (`RequestHandler<Map<String, Object>, Map<String, Object>>`) processing `POC2_PAYMENT_RECONCILIATION` (`poc2-payments`) and `POC4_SETTLEMENT_CLEARING` (`poc4-settlements`) payloads.
- **Source Ref:** [`pom.xml`](infrastructure/aws-lambda/pom.xml#L1-L27), [`BankingLambdaHandler.java`](infrastructure/aws-lambda/src/main/java/com/banking/lambda/BankingLambdaHandler.java#L15-L53)

### Q197. How does `BankingLambdaHandlerTest` verify serverless Lambda execution locally without an AWS account?
**A:** It passes a mock `com.amazonaws.services.lambda.runtime.Context` and sample POC 2 / POC 4 event maps directly to `handleRequest(...)`, asserting `"LAMBDA_PROCESSED"`, `elasticIndex`, `functionName`, and `recordsProcessed`.
- **Source Ref:** [`BankingLambdaHandlerTest.java`](infrastructure/aws-lambda/src/test/java/com/banking/lambda/BankingLambdaHandlerTest.java#L1-L35)

### Q198. How does Terraform (`lambda.tf`) deploy both Lambda functions and expose HTTPS endpoints for EC2 containers?
**A:** `lambda.tf` creates an IAM execution role (`AWSLambdaBasicExecutionRole`), deploys `poc2-payment-reconcile-lambda` and `poc4-settlement-clearing-lambda` (`runtime = "java21"`, `512MB`, `banking-aws-lambda-1.0.0-SNAPSHOT.jar`), and attaches `aws_lambda_function_url` resources exported in `outputs.tf`.
- **Source Ref:** [`lambda.tf`](infrastructure/aws-ec2/terraform/lambda.tf#L1-L66), [`outputs.tf`](infrastructure/aws-ec2/terraform/outputs.tf#L1-L23)

### Q199. What end-to-end flow connects EC2, Spring Batch 6, Elasticsearch 8.17, and AWS Lambda in POC 2 & POC 4?
**A:** Triggering `/batch/reconcile` (POC 2) or `/batch/clearing` (POC 4) on EC2 executes Spring Batch chunk steps writing `ElasticBankingDocument` records into `poc2-payments` / `poc4-settlements` and ends with a Tasklet POSTing batch telemetry to the AWS Lambda Function URL via Resilience4j Circuit Breaker.
- **Source Ref:** [`PaymentReconciliationBatchConfig.java`](poc-2-payment-platform/payment-platform-service/src/main/java/com/banking/poc2/batch/PaymentReconciliationBatchConfig.java#L118-L150), [`SettlementClearingBatchConfig.java`](poc-4-settlement-platform/settlement-service/src/main/java/com/banking/poc4/batch/SettlementClearingBatchConfig.java#L92-L127)

### Q200. How does a developer confirm all 22 Maven modules (including Labs, POC 1–6, Gateway, AWS Lambda) and all 7 UIs build and pass cleanly after any change?
**A:** Run `.\verify-all.ps1` (executes `build.ps1 test` across all 22 Maven modules + `npm run check` across `shared-kit` & POC 1–6 React frontends) followed by `.\build.ps1 package -DskipTests` to build every deployable Spring Boot & Lambda JAR.
- **Source Ref:** [`verify-all.ps1`](verify-all.ps1#L1-L21), [`README.md`](README.md#L46-L56)

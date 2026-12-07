# Enterprise Banking Suite — Complete UI & React 19 Hooks LLD Architecture (All 6 Projects + Shared Kit)

> **Single-File Frontend Architecture Blueprint** covering **pure React 19 Hooks (`.js` / `.jsx`, zero TypeScript)**, **Zustand 5 (all 6 middleware)**, **Axios JWT Interceptors**, **WebFlux SSE (`EventSource`)**, **Vite 6 Builds**, and **AWS EC2 Nginx Edge Routing** across **`@banking/shared-kit`** and **`@banking/poc1-ui` – `@banking/poc6-ui`**.

---

## 1. Platform-Wide UI, Hook & Backend Communication Flow

```mermaid
flowchart TB
    subgraph Browser["Browser — React 19 Pure Hooks (.jsx)"]
      SHELL["BankingShell.jsx<br/>useId, useBankingThemeStyle, useAuth, useOAuth2, useSagaStore"]
      POCS["POC 1–6 App.jsx (:3001–:3006)<br/>useActionState, useOptimistic, useTransition, useDeferredValue, useSyncExternalStore, useEffectEvent, useImperativeHandle"]
      HOOKS["shared-kit/src/hooks.js<br/>useAuth, useJwt, useOAuth2, useAxiosInterceptor, useApi, useWebSocket, useKafkaEvents, useDebounce"]
      ZUSTAND["shared-kit/src/stores.js (Zustand 5)<br/>useAuthStore (persist+devtools+subscribeWithSelector)<br/>useSagaStore (immer+devtools+combine)<br/>useAuditEventStore (redux+devtools)"]
    end

    subgraph Edge["Gateway, Auth & Reactive Streams"]
      KC["Keycloak 26 OIDC (:8180)"]
      NGINX["AWS EC2 Nginx (:80) / Vite Dev Proxy (/api)"]
      GW["Spring Cloud Gateway WebFlux (:8080)"]
      SSE["WebFlux Sinks.Many SSE (/reactive/stream) + /graphql<br/>ALL 6 POCs (:8081–:8088) | gRPC (:9091–:9096)"]
    end

    POCS --> SHELL
    POCS --> HOOKS
    SHELL --> HOOKS
    SHELL --> ZUSTAND
    HOOKS --> ZUSTAND
    HOOKS -->|"OIDC PKCE / JWT"| KC
    HOOKS -->|"Axios Bearer Token"| NGINX --> GW
    SSE -->|"EventSource (proxy_buffering off)"| POCS
```

---

## 2. Master React 19 Built-In Hooks & Zustand 5 Middleware Matrix

Every React 19 hook and Zustand 5 middleware below is implemented in `.js` / `.jsx` and built via `vite build` / `node --check`:

| Hook / Middleware | Where Used (Exact File & Symbol) | Why Used (Engineering Rationale) |
|---|---|---|
| **`useState`** | All 6 POCs + `hooks.js` (`useApi`, `useWebSocket`, `useDebounce`, `usePagination`) | Local synchronous UI input, validation status, and async fetch state. |
| **`useEffect`** | `hooks.js` (`useAxiosInterceptor`, `useWebSocket`, `useDebounce`), POC 2, 3, 5, 6 `App.jsx` | Subscribes/unsubscribes Axios request interceptors, `WebSocket`, `EventSource` SSE streams, and timers cleanly on unmount. |
| **`useContext`** | `hooks.js` (`BankingAuthContext` in `useOAuth2`, `useAxiosInterceptor`) | Shares Gateway/Keycloak/Realm endpoints across all 6 micro-frontends without prop drilling. |
| **`useReducer`** | POC 1 (`onboardingReducer`), POC 4 (`modeReducer`: `XA_2PC` \| `SAGA` \| `OUTBOX`) | Enforces deterministic state transitions for multi-step onboarding traces and consistency-mode switching. |
| **`useCallback`** | `hooks.js` (`useOAuth2`, `useApi`, `usePagination`), POC 1, 2, 3, 4 `App.jsx` | Memoizes async triggers and dispatch handlers to avoid recreating effects or breaking child props. |
| **`useMemo`** | `hooks.js` (`useJwt`, `useAxiosInterceptor`, `usePermissions`), POC 5 `App.jsx` (`filtered`) | Caches expensive JWT base64 decoding, Axios instance creation, and 500-alert list filtering. |
| **`useRef`** | `hooks.js` (`useWebSocket`), POC 1 (`kycRef`, `cardRef`, `inputRef`), POC 3 (`inspectorRef`), POC 6 (`boxRef`) | Holds mutable WebSocket/DOM references without triggering re-renders. |
| **`useImperativeHandle` + `forwardRef`** | POC 1 (`KycInspector`: `focusNotes`, `resetNotes`), POC 3 (`XmlInspector`: `validateXml`) | Exposes controlled imperative commands from child inspector widgets to parent form/dispatch actions. |
| **`useLayoutEffect`** | POC 1 (`cardRef` width measurement), POC 6 (`boxRef` height measurement) | Reads DOM bounding geometry synchronously after mutation before browser paint to prevent layout flicker. |
| **`useInsertionEffect`** | `hooks.js` (`useBankingThemeStyle`) | Injects `<style data-banking-theme="true">` into `<head>` *before* layout effects read computed styles. |
| **`useDebugValue`** | `hooks.js` (`useAuth`, `useKafkaEvents`, `useSagaStatus`, `useDebounce`) | Surfaces readable session, Kafka topic, Saga status, and debounce labels in React DevTools. |
| **`useId`** | `BankingShell.jsx` (`headingId`), POC 1 `App.jsx` (`emailId`) | Generates hydration-safe, unique `aria-labelledby` and `<label htmlFor>` IDs across shared layouts. |
| **`useTransition`** | POC 2, POC 4, POC 5 `App.jsx` (`startTransition`, `isPending`) | Marks non-urgent UI updates (risk threshold toggle, batch list updates) interruptible so typing stays responsive. |
| **`useDeferredValue`** | POC 5 `App.jsx` (`deferredQuery = useDeferredValue(query)`) | Keeps search input instantaneous while deferring filtering over 500 fraud alert records. |
| **`useOptimistic`** | POC 2 (`optimisticPayments`), POC 4 (`batches`) | Immediately renders `OPTIMISTIC_PENDING` payments and settlement batches while API Saga calls complete in background. |
| **`useActionState`** | POC 1 (`submitOnboarding`), POC 2 (`submitPayment`) | Binds React 19 `<form action={...}>` submissions with automatic `isPending` state and async result tracking. |
| **`useSyncExternalStore`** | POC 2 (`externalFeed`), POC 6 (`incidentExternalStore`) | Subscribes tear-free to non-React external streaming feeds and AIOps alert stores. |
| **`useEffectEvent`** | POC 2 (`onFeedHeartbeat`), POC 5 (`onThresholdChange`), POC 6 (`onIncidentCountChange`) | Reads latest non-reactive values inside `useEffect` callbacks without re-subscribing effects unnecessarily. |
| **Zustand `persist` + `devtools` + `subscribeWithSelector`** | `stores.js` (`useAuthStore`) | Persists auth username/roles in storage, inspects actions in Redux DevTools, and allows granular selector subscriptions. |
| **Zustand `immer` + `devtools` + `combine`** | `stores.js` (`useSagaStore`) | Allows clean mutable-style updates (`draft.sagas[id].steps.push(...)`) with immutable state safety and inferred action grouping. |
| **Zustand `redux` + `devtools`** | `stores.js` (`useAuditEventStore`) | Supports strict Redux reducer (`AUDIT_APPEND`, `AUDIT_CLEAR`) patterns for audit trails. |

---

## 3. Shared Frontend Kit (`shared-platform/frontend/shared-kit/`)

### LLD Component & Hook Architecture
```mermaid
classDiagram
    class stores_js {
        +useAuthStore (persist, devtools, subscribeWithSelector)
        +useSagaStore (immer, devtools, combine)
        +useAuditEventStore (redux, devtools)
    }
    class hooks_js {
        +BankingAuthContext
        +useAuth()
        +useJwt()
        +useOAuth2()
        +refreshAccessTokenSingleFlight(fn)
        +sanitizeSafeUrl(url)
        +useAxiosInterceptor()
        +useApi(url) [AbortController]
        +useWebSocket(wsUrl)
        +useKafkaEvents(topic, wsUrl)
        +useAccount(id) / useTransaction(id)
        +useSagaStatus(sagaId) / useIncident(id) / useFraudAlerts()
        +useDebounce(val, ms) / usePagination() / usePermissions(role)
        +useBankingThemeStyle(css)
    }
    class BankingShell_jsx {
        +BankingErrorBoundary
        +LazySagaTimeline (React.lazy + Suspense)
        +BankingShell(pocTitle, pocNumber, docsUrl, children)
    }
    BankingShell_jsx --> hooks_js
    BankingShell_jsx --> stores_js
    hooks_js --> stores_js
```

- **Why Shared Kit:** Eliminates duplicated auth, single-flight 401 token refresh (`refreshAccessTokenSingleFlight`), `AbortController` cleanup in `useApi`, URL scheme XSS filtering (`sanitizeSafeUrl`), `<BankingErrorBoundary>` + `React.lazy`/`<Suspense>` isolation, OIDC PKCE redirects, and Zustand store boilerplate across all 6 POC UIs.

---

## 4. Per-POC UI & React Hooks LLD (POC 1 – POC 6)

### POC 1 UI — Digital Banking & Account Management (`:3001`, `poc-1-account-management/frontend/`)
- **Flow:** `main.jsx` → `App.jsx` inside `BankingShell` → `useLayoutEffect` measures `cardRef` width → user optionally clicks `Focus KYC Note` (`useCallback` → `kycRef.current.focusNotes()` via `useImperativeHandle`) → submits React 19 `<form action={submitOnboarding}>` (`useActionState`) → `dispatch` updates `useReducer` trace → `useAxiosInterceptor().post('/api/v1/onboarding', ...)` → updates Zustand `useSagaStore.upsertSaga(...)` rendered in `BankingShell`.
- **React Hooks Used:** `useActionState`, `useId`, `useImperativeHandle`, `forwardRef`, `useLayoutEffect`, `useReducer`, `useCallback`, `useRef`, `useState`, plus `useSagaStore`, `useAxiosInterceptor`.
- **Why Used:** `useActionState` handles async form pending/result cleanly; `useImperativeHandle` lets parent trigger child focus without lifting internal note input state; `useLayoutEffect` reads card geometry before paint.

### POC 2 UI — Real-Time Payment & Transaction Platform (`:3002`, `poc-2-payment-platform/frontend/`)
- **Flow:** `useEffect` opens `EventSource('/api/v1/payments/reactive/stream')` and bumps `externalFeed` subscribed via `useSyncExternalStore`; clicking `Check WebClient Pre-Check Quote` triggers `useCallback` calling `GET /api/v1/payments/reactive/quote` (Spring WebFlux `WebClient`); submitting payment `<form action={submitPayment}>` invokes `useActionState` + `useOptimistic` (`OPTIMISTIC_PENDING`) + `useTransition` + `POST /api/v1/payments`; `useEffectEvent` logs heartbeat without re-binding effect.
- **React Hooks Used:** `useActionState`, `useOptimistic`, `useTransition`, `useSyncExternalStore`, `useEffectEvent`, `useCallback`, `useEffect`, `useState`, plus `useAxiosInterceptor`.
- **Why Used:** `useOptimistic` + `useTransition` deliver instant payment feedback during Saga settlement; `useSyncExternalStore` keeps SSE feed ticks tear-free under concurrent rendering.

### POC 3 UI — Enterprise Integration & Core Banking Middleware (`:3003`, `poc-3-integration-platform/frontend/`)
- **Flow:** User edits SWIFT/XML payload in controlled `<textarea>` (`useState`) → `useEffect` subscribes to `EventSource('/api/v1/integration/reactive/stream')` → clicking `Validate Camel Route Payload` or `Dispatch via WebFlux WebClient` invokes `inspectorRef.current.validateXml()` (`useImperativeHandle` + `forwardRef`) → if valid, `useCallback` sends `POST /api/v1/integration/reactive/dispatch` (`WebClient` reactive endpoint) and displays ACK or `QUEUED_DLQ_FALLBACK`.
- **React Hooks Used:** `useImperativeHandle`, `forwardRef`, `useCallback`, `useEffect`, `useRef`, `useState`, plus `useAxiosInterceptor`.
- **Why Used:** Prevents malformed `<malformed>` payloads at the UI boundary via `XmlInspector` before hitting Camel / WebFlux partner routes.

### POC 4 UI — Distributed Transaction & Settlement Platform (`:3004`, `poc-4-settlement-platform/frontend/`)
- **Flow:** User toggles distributed consistency strategy (`XA_2PC` | `SAGA` | `OUTBOX`) via `useReducer(modeReducer, 'SAGA')` → clicking `Run Settlement` calls memoized `useCallback` wrapped in `startTransition` (`useTransition`) to append `addOptimisticBatch(...)` (`useOptimistic`).
- **React Hooks Used:** `useReducer`, `useOptimistic`, `useTransition`, `useCallback`, `BankingShell`.
- **Why Used:** `useReducer` models explicit consistency-mode transitions cleanly while `useTransition` + `useOptimistic` keep batch triggers responsive.

### POC 5 UI — Real-Time Fraud Detection & Risk Engine (`:3005`, `poc-5-fraud-engine/frontend/`)
- **Flow:** `useEffect` opens `EventSource('/api/v1/fraud/reactive/stream')` against POC 5 WebFlux Netty (`:8088`) → typing in account filter updates `query` (`useState`) immediately while `useDeferredValue(query)` and custom `useDebounce(query, 150)` prevent UI lag → `useMemo` filters 500 alerts by `minScore` & `deferredQuery` → `startTransition` switches `70+` / `85+` risk threshold → `useEffectEvent` logs threshold changes cleanly.
- **React Hooks Used:** `useDeferredValue`, `useTransition`, `useMemo`, `useEffectEvent`, `useEffect`, `useState`, custom `useDebounce` (`useDebugValue` + `useEffect`).
- **Why Used:** Decouples urgent keystroke responsiveness from heavy fraud-alert filtering and live SSE streams.

### POC 6 UI — ITSM Automation & AIOps Platform (`:3006`, `poc-6-itsm-automation/frontend/`)
- **Flow:** `useSyncExternalStore` subscribes to `incidentExternalStore` (`P1_CRITICAL` / `RECOVERING` / `CLOSED`) → clicking `Simulate HTTP 500 Alert` triggers external store listeners → `useLayoutEffect` recalculates `boxRef` timeline container height synchronously when incident count changes → `useEffect` calls `useEffectEvent(onIncidentCountChange)` to trace count updates cleanly.
- **React Hooks Used:** `useSyncExternalStore`, `useLayoutEffect`, `useEffectEvent`, `useEffect`, `useRef`, `useState`, `BankingShell`.
- **Why Used:** Mirrors real-time external AIOps alert feeds with tear-free snapshots (`useSyncExternalStore`) and flicker-free height tracking (`useLayoutEffect`).

---

## 5. Build, Verification & EC2 Serving
- **Build & Check All 7 UIs:** `npm run check` (`node --check` on `shared-kit`, `vite build` on `poc-1`..`poc-6` using `esbuild: { jsx: 'automatic' }`)
- **Vite Dev Proxy (`vite.config.js`):** Proxies `/api` to `http://localhost:8080` (Spring Cloud API Gateway) on ports `3001`–`3006`
- **AWS EC2 Production Edge (`infrastructure/aws-ec2/nginx-ec2.conf`):** Serves static Vite `dist/` bundles at `/poc1/`–`/poc6/` and proxies `/api/` with `proxy_buffering off` for WebFlux SSE.

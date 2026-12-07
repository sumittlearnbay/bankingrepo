# `@banking/shared-kit` — Shared React 19 Hooks & Zustand 5 Architecture

Pure JavaScript / JSX workspace (`zero TypeScript`) consumed by all 6 POC UIs (`@banking/poc1-ui` – `@banking/poc6-ui`).

## 1. Module Structure
- [`src/index.js`](src/index.js) — Public exports (`stores.js`, `hooks.js`, `BankingShell.jsx`)
- [`src/stores.js`](src/stores.js) — Zustand 5 stores showcasing all 6 middleware:
  - `useAuthStore`: `devtools` + `subscribeWithSelector` + `persist` (`banking-auth-storage`)
  - `useSagaStore`: `devtools` + `immer` + `combine` (`upsertSaga`, `appendStep`)
  - `useAuditEventStore`: `devtools` + `redux` (`AUDIT_APPEND`, `AUDIT_CLEAR`)
- [`src/hooks.js`](src/hooks.js) — 16 reusable hooks + `BankingAuthContext` + security/concurrency helpers:
  - Auth/Security: `useAuth` (`useDebugValue`), `useJwt` (`useMemo`), `useOAuth2` (`useContext`, `useCallback`), `usePermissions` (`useMemo`), `refreshAccessTokenSingleFlight` (401 single-flight token refresh mutex), `sanitizeSafeUrl` (URL scheme XSS whitelist blocking `javascript:`/`data:`)
  - Networking/Streams: `useAxiosInterceptor` (`useMemo`, `useEffect` Bearer injector + automatic 401 single-flight retry), `useApi` (`useState`, `useCallback`, `useRef` + `AbortController` automatic cancellation & `axios.isCancel` filtering), `useWebSocket` (`useRef`, `useState`, `useEffect`), `useKafkaEvents` (`useDebugValue`)
  - Domain & Utility: `useAccount`, `useTransaction`, `useSagaStatus`, `useIncident`, `useFraudAlerts`, `useDebounce`, `usePagination`, `useBankingThemeStyle` (`useInsertionEffect`)
- [`src/BankingShell.jsx`](src/BankingShell.jsx) — Shared POC layout header, Keycloak demo login/logout, `BankingErrorBoundary` (`getDerivedStateFromError`/`componentDidCatch` + retry recovery), `React.lazy` + `<Suspense>` `LazySagaTimeline`, `sanitizeSafeUrl` external doc link protection, and `useId` / `useBankingThemeStyle`.

## 2. Check Command
```powershell
npm --prefix shared-platform/frontend/shared-kit run check
# Runs: node --check src/index.js && node --check src/stores.js && node --check src/hooks.js
```

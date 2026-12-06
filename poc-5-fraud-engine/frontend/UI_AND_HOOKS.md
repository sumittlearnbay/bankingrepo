# POC 5 UI — Real-Time Fraud Detection & Risk Engine (`:3005`, `@banking/poc5-ui`)

## 1. Component & Hook Flow ([`src/App.jsx`](src/App.jsx), [`src/main.jsx`](src/main.jsx))

```mermaid
flowchart LR
    INPUT["Account Filter Input (useState)"] -->|"useDeferredValue + useDebounce"| MEMO["useMemo (Filter 500 Alerts)"]
    TOGGLE["Risk Toggle 70+/85+ (useTransition)"] --> MEMO
    SSE["EventSource /api/v1/fraud/reactive/stream"] -->|"useEffect"| LIVE["Live WebFlux Alert Counter"]
    TOGGLE -->|"useEffect + useEffectEvent"| LOG["onThresholdChange Debug Log"]
```

## 2. React 19 Hooks & Why Used
- **`useDeferredValue` + `useDebounce`**: Keeps typing smooth while deferring filtering over 500 alerts.
- **`useTransition`**: Marks risk threshold switching (`70+` ↔ `85+`) non-blocking (`isPending`).
- **`useMemo`**: Recomputes filtered alerts only when `deferredQuery` or `minScore` changes.
- **`useEffectEvent` + `useEffect`**: Reads latest `debouncedQuery` when `minScore` changes without stale-closure or extra re-runs, and manages WebFlux SSE subscription (`:8088`).

## 3. Run & Build
```powershell
npm --prefix poc-5-fraud-engine/frontend run dev    # http://localhost:3005 (/api -> :8080)
npm --prefix poc-5-fraud-engine/frontend run build  # Vite dist/
```

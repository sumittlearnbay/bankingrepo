# POC 2 UI — Real-Time Payment & Transaction Platform (`:3002`, `@banking/poc2-ui`)

## 1. Component & Hook Flow ([`src/App.jsx`](src/App.jsx), [`src/main.jsx`](src/main.jsx))

```mermaid
flowchart LR
    SSE["EventSource /api/v1/payments/reactive/stream"] -->|"bump()"| EXT["externalFeed (useSyncExternalStore)"]
    QUOTE["Check WebClient Quote (useCallback)"] -->|"GET /api/v1/payments/reactive/quote"| GW["Gateway -> POC 2 WebClient"]
    FORM["Payment Form (useActionState)"] -->|"useOptimistic + useTransition"| LIST["Immediate OPTIMISTIC_PENDING List"]
    FORM -->|"POST /api/v1/payments"| GW
```

## 2. React 19 Hooks & Why Used
- **`useActionState`**: Drives async instant payment form submission (`submitPayment`, `isSubmitting`).
- **`useOptimistic`**: Displays `OPTIMISTIC_PENDING` payment rows immediately while `POST /api/v1/payments` executes.
- **`useTransition`**: Keeps UI responsive when committing settled payments and stream ticks.
- **`useSyncExternalStore`**: Subscribes tear-free to `externalFeed` updated by WebFlux SSE (`EventSource`).
- **`useEffectEvent` + `useEffect`**: Logs stream heartbeats cleanly without re-creating effect listeners.
- **`useCallback`**: Memoizes `fetchReactiveQuote` calling POC 2's WebFlux `WebClient` endpoint.

## 3. Run & Build
```powershell
npm --prefix poc-2-payment-platform/frontend run dev    # http://localhost:3002 (/api -> :8080)
npm --prefix poc-2-payment-platform/frontend run build  # Vite dist/
```

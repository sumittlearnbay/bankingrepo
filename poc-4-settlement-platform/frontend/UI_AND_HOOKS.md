# POC 4 UI — Distributed Transaction & Settlement Platform (`:3004`, `@banking/poc4-ui`)

## 1. Component & Hook Flow ([`src/App.jsx`](src/App.jsx), [`src/main.jsx`](src/main.jsx))

```mermaid
flowchart LR
    MODE["Mode Buttons: XA_2PC | SAGA | OUTBOX"] -->|"useReducer(modeReducer)"| STATE["Active Consistency Model"]
    RUN["Run Settlement (useCallback + useTransition)"] -->|"addOptimisticBatch"| OPT["useOptimistic Batch List"]
```

## 2. React 19 Hooks & Why Used
- **`useReducer`**: Enforces clean transitions across `XA_2PC`, `SAGA`, and `OUTBOX` settlement architectures.
- **`useTransition`**: Wraps batch submission in `startTransition` with `isPending` indicator (`(Settling...)`).
- **`useOptimistic`**: Shows new settlement batches immediately tagged with the active consistency model.
- **`useCallback`**: Memoizes `runBatch` against `addOptimisticBatch` and `mode`.

## 3. Run & Build
```powershell
npm --prefix poc-4-settlement-platform/frontend run dev    # http://localhost:3004 (/api -> :8080)
npm --prefix poc-4-settlement-platform/frontend run build  # Vite dist/
```

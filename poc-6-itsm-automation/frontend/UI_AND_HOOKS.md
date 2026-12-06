# POC 6 UI — ITSM Automation & AIOps Platform (`:3006`, `@banking/poc6-ui`)

## 1. Component & Hook Flow ([`src/App.jsx`](src/App.jsx), [`src/main.jsx`](src/main.jsx))

```mermaid
flowchart LR
    BTN["Simulate HTTP 500 Alert"] -->|"trigger('P1_CRITICAL')"| EXT["incidentExternalStore"]
    EXT -->|"useSyncExternalStore"| LIST["Live Incident List"]
    LIST -->|"useLayoutEffect + boxRef"| HEIGHT["Timeline Height Measurement"]
    LIST -->|"useEffect + useEffectEvent"| EVT["onIncidentCountChange"]
```

## 2. React 19 Hooks & Why Used
- **`useSyncExternalStore`**: Subscribes tear-free to `incidentExternalStore` snapshots for external AIOps alert events.
- **`useLayoutEffect` + `useRef`**: Measures `boxRef` height synchronously after DOM updates before paint.
- **`useEffectEvent` + `useEffect`**: Tracks incident count changes cleanly inside an effect callback.
- **`useState`**: Tracks measured timeline height in pixels.

## 3. Run & Build
```powershell
npm --prefix poc-6-itsm-automation/frontend run dev    # http://localhost:3006 (/api -> :8080)
npm --prefix poc-6-itsm-automation/frontend run build  # Vite dist/
```

# POC 3 UI — Enterprise Integration & Core Banking Middleware (`:3003`, `@banking/poc3-ui`)

## 1. Component & Hook Flow ([`src/App.jsx`](src/App.jsx), [`src/main.jsx`](src/main.jsx))

```mermaid
flowchart LR
    XML["Textarea XML Payload (useState)"] --> INSP["XmlInspector (forwardRef + useImperativeHandle)"]
    BTN["Dispatch via WebFlux WebClient (useCallback)"] -->|"validateXml()"| INSP
    BTN -->|"POST /api/v1/integration/reactive/dispatch"| GW["Gateway -> POC 3 WebClient"]
    SSE["EventSource /api/v1/integration/reactive/stream"] -->|"useEffect"| STATUS["Live Dispatch Status"]
```

## 2. React 19 Hooks & Why Used
- **`useImperativeHandle` + `forwardRef` + `useRef`**: Exposes `validateXml()` on `XmlInspector` to detect `<malformed>` XML before partner dispatch.
- **`useCallback`**: Memoizes `triggerReactiveDispatch` calling POC 3's WebFlux `WebClient` endpoint with fallback handling.
- **`useEffect`**: Subscribes to `/api/v1/integration/reactive/stream` SSE updates and closes `EventSource` on unmount.
- **`useState` + `useAxiosInterceptor`**: Manages XML payload, dispatch status, and JWT-authenticated Axios requests.

## 3. Run & Build
```powershell
npm --prefix poc-3-integration-platform/frontend run dev    # http://localhost:3003 (/api -> :8080)
npm --prefix poc-3-integration-platform/frontend run build  # Vite dist/
```

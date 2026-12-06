# POC 1 UI — Digital Banking & Account Management (`:3001`, `@banking/poc1-ui`)

## 1. Component & Hook Flow ([`src/App.jsx`](src/App.jsx), [`src/main.jsx`](src/main.jsx))

```mermaid
flowchart LR
    MAIN["main.jsx (createRoot)"] --> APP["App.jsx + BankingShell"]
    APP -->|"useLayoutEffect"| CARD["cardRef width measurement"]
    APP -->|"useImperativeHandle + forwardRef"| KYC["KycInspector (focusNotes / resetNotes)"]
    APP -->|"useActionState + useReducer"| FORM["Onboarding Form -> POST /api/v1/onboarding"]
    FORM -->|"useAxiosInterceptor + useSagaStore"| SHELL["BankingShell Saga Timeline"]
```

## 2. React 19 Hooks & Why Used
- **`useActionState`**: Manages `<form action={submitOnboarding}>` submission, async `isPending`, and result status message.
- **`useId`**: Generates accessible unique ID linking `<label htmlFor={emailId}>` and customer email `<input>`.
- **`useImperativeHandle` + `forwardRef` + `useRef`**: Allows parent `Focus KYC Note` (`useCallback`) to focus `KycInspector` input imperatively.
- **`useLayoutEffect`**: Measures `cardRef.current.getBoundingClientRect().width` synchronously before paint.
- **`useReducer`**: Deterministic step trace (`READY` -> `SUBMITTED:<email>`).
- **Zustand (`useSagaStore`)**: Pushes executed `POC1_ACCOUNT_ONBOARDING` Saga steps into shared timeline.

## 3. Run & Build
```powershell
npm --prefix poc-1-account-management/frontend run dev    # http://localhost:3001 (/api -> :8080)
npm --prefix poc-1-account-management/frontend run build  # Vite dist/
```

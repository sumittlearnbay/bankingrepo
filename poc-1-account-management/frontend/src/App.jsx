import React, {
  forwardRef,
  useActionState,
  useCallback,
  useId,
  useImperativeHandle,
  useLayoutEffect,
  useReducer,
  useRef,
  useState,
} from 'react';
import { BankingShell, useAxiosInterceptor, useSagaStore } from '@banking/shared-kit';

const KycInspector = forwardRef((_, ref) => {
  const [notes, setNotes] = useState('KYC Ready');
  const inputRef = useRef(null);

  useImperativeHandle(ref, () => ({
    focusNotes: () => inputRef.current?.focus(),
    resetNotes: () => setNotes('KYC Reset'),
  }));

  return (
    <div style={{ padding: 8, border: '1px dashed #94a3b8', marginBottom: 12 }}>
      <label>KYC Verification Note: </label>
      <input ref={inputRef} value={notes} onChange={(e) => setNotes(e.target.value)} />
    </div>
  );
});

function onboardingReducer(state, action) {
  return action.type === 'NEXT_STEP' ? [...state, action.step] : [];
}

export function App() {
  const emailId = useId();
  const api = useAxiosInterceptor();
  const upsertSaga = useSagaStore((s) => s.upsertSaga);
  const kycRef = useRef(null);
  const cardRef = useRef(null);
  const [panelWidth, setPanelWidth] = useState(0);
  const [steps, dispatch] = useReducer(onboardingReducer, ['READY']);

  useLayoutEffect(() => {
    if (cardRef.current) {
      setPanelWidth(cardRef.current.getBoundingClientRect().width);
    }
  }, []);

  const focusKycNotes = useCallback(() => kycRef.current?.focusNotes(), []);

  const [formState, submitOnboarding, isPending] = useActionState(
    async (_prev, formData) => {
      const fullName = String(formData.get('fullName') || '');
      const email = String(formData.get('email') || '');
      dispatch({ type: 'NEXT_STEP', step: `SUBMITTED:${email}` });
      try {
        const res = await api.post('/api/v1/onboarding', {
          idempotencyKey: `ui-${Date.now()}`,
          fullName,
          email,
          initialDeposit: 500,
          simulateFailure: false,
        });
        upsertSaga({
          sagaId: res.data.sagaId,
          sagaType: 'POC1_ACCOUNT_ONBOARDING',
          status: res.data.status,
          steps: ['CUSTOMER_REGISTRATION', 'KYC_VERIFICATION', 'CREATE_ACCOUNT', 'ACTIVATE_ACCOUNT'],
        });
        return { message: `Onboarded ${fullName} (${res.data.status})` };
      } catch {
        return { message: `API Demo Mode (offline): ${fullName} queued` };
      }
    },
    { message: 'Idle' }
  );

  return (
    <BankingShell pocNumber={1} pocTitle="Digital Banking & Account Management">
      <div ref={cardRef}>
        <p>Measured Layout Width: {Math.round(panelWidth)}px | Workflow Trace: {steps.join(' -> ')}</p>
        <KycInspector ref={kycRef} />
        <button type="button" onClick={focusKycNotes}>Focus KYC Note</button>
        <form action={submitOnboarding} style={{ marginTop: 12, display: 'grid', gap: 8, maxWidth: 380 }}>
          <input name="fullName" placeholder="Full Name" required />
          <label htmlFor={emailId}>Customer Email</label>
          <input id={emailId} name="email" type="email" placeholder="alice@bank.local" required />
          <button type="submit" disabled={isPending}>{isPending ? 'Onboarding...' : 'Start Onboarding Saga'}</button>
        </form>
        <p>Status: {formState.message}</p>
      </div>
    </BankingShell>
  );
}

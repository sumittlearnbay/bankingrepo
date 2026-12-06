import React, { useActionState, useId, useImperativeHandle, useLayoutEffect, useReducer, useRef, useState } from 'react';
import { BankingShell, useAxiosInterceptor, useSagaStore } from '@banking/shared-kit';

export interface KycInspectorHandle {
  focusNotes: () => void;
  resetNotes: () => void;
}

const KycInspector = React.forwardRef<KycInspectorHandle>((_, ref) => {
  const [notes, setNotes] = useState('KYC Ready');
  const inputRef = useRef<HTMLInputElement>(null);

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

type OnboardingAction = { type: 'NEXT_STEP'; step: string } | { type: 'RESET' };

function onboardingReducer(state: string[], action: OnboardingAction): string[] {
  return action.type === 'NEXT_STEP' ? [...state, action.step] : [];
}

export function App() {
  const emailId = useId();
  const api = useAxiosInterceptor();
  const upsertSaga = useSagaStore((s) => s.upsertSaga);
  const kycRef = useRef<KycInspectorHandle>(null);
  const cardRef = useRef<HTMLDivElement>(null);
  const [panelWidth, setPanelWidth] = useState(0);
  const [steps, dispatch] = useReducer(onboardingReducer, ['READY']);

  useLayoutEffect(() => {
    if (cardRef.current) {
      setPanelWidth(cardRef.current.getBoundingClientRect().width);
    }
  }, []);

  const [formState, submitOnboarding, isPending] = useActionState(
    async (_prev: { message: string }, formData: FormData) => {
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
      } catch (err) {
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
        <button type="button" onClick={() => kycRef.current?.focusNotes()}>Focus KYC Note</button>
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

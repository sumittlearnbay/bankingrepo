import React, { useCallback, useOptimistic, useReducer, useTransition } from 'react';
import { BankingShell } from '@banking/shared-kit';

function modeReducer(_state, action) {
  return action.mode;
}

export function App() {
  const [mode, dispatch] = useReducer(modeReducer, 'SAGA');
  const [isPending, startTransition] = useTransition();
  const [batches, addOptimisticBatch] = useOptimistic(
    ['BATCH-001 (BALANCED)'],
    (state, item) => [item, ...state]
  );

  const runBatch = useCallback(() => {
    startTransition(() => {
      addOptimisticBatch(`BATCH-${Date.now()} (${mode} OPTIMISTIC)`);
    });
  }, [addOptimisticBatch, mode]);

  return (
    <BankingShell pocNumber={4} pocTitle="Distributed Transaction & Settlement Platform">
      <p>Active Consistency Model (useReducer): <strong>{mode}</strong> {isPending ? '(Settling...)' : ''}</p>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <button type="button" onClick={() => dispatch({ mode: 'XA_2PC' })}>XA / 2PC</button>
        <button type="button" onClick={() => dispatch({ mode: 'SAGA' })}>Saga Orchestration</button>
        <button type="button" onClick={() => dispatch({ mode: 'OUTBOX' })}>Transactional Outbox</button>
        <button type="button" onClick={runBatch}>Run Settlement</button>
      </div>
      <ul>{batches.map((b) => <li key={b}>{b}</li>)}</ul>
    </BankingShell>
  );
}

import React, { useOptimistic, useReducer } from 'react';
import { BankingShell } from '@banking/shared-kit';

type SettlementAction = { type: 'MODE'; mode: 'XA_2PC' | 'SAGA' | 'OUTBOX' };

export function App() {
  const [mode, dispatch] = useReducer((_: string, a: SettlementAction) => a.mode, 'SAGA');
  const [batches, addOptimisticBatch] = useOptimistic<string[], string>(
    ['BATCH-001 (BALANCED)'],
    (state, item) => [item, ...state]
  );

  return (
    <BankingShell pocNumber={4} pocTitle="Distributed Transaction & Settlement Platform">
      <p>Active Consistency Model (useReducer): <strong>{mode}</strong></p>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <button onClick={() => dispatch({ type: 'MODE', mode: 'XA_2PC' })}>XA / 2PC</button>
        <button onClick={() => dispatch({ type: 'MODE', mode: 'SAGA' })}>Saga Orchestration</button>
        <button onClick={() => dispatch({ type: 'MODE', mode: 'OUTBOX' })}>Transactional Outbox</button>
        <button onClick={() => addOptimisticBatch(`BATCH-${Date.now()} (OPTIMISTIC)`)}>Run Settlement</button>
      </div>
      <ul>{batches.map((b) => <li key={b}>{b}</li>)}</ul>
    </BankingShell>
  );
}

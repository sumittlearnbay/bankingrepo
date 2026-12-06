import React, { useDeferredValue, useEffect, useEffectEvent, useMemo, useState, useTransition } from 'react';
import { BankingShell, useDebounce } from '@banking/shared-kit';

const SAMPLE_ALERTS = Array.from({ length: 500 }, (_, i) => ({
  id: `ALT-${i + 1}`,
  account: `ACC-${(i % 50) + 1}`,
  score: 50 + (i % 50),
}));

export function App() {
  const [query, setQuery] = useState('');
  const deferredQuery = useDeferredValue(query);
  const debouncedQuery = useDebounce(query, 150);
  const [minScore, setMinScore] = useState(70);
  const [isPending, startTransition] = useTransition();
  const [liveSseEvents, setLiveSseEvents] = useState<string[]>([]);

  const onThresholdChange = useEffectEvent((score: number) => {
    console.debug('Fraud risk threshold updated:', score, 'debounced:', debouncedQuery);
  });

  useEffect(() => {
    onThresholdChange(minScore);
  }, [minScore]);

  useEffect(() => {
    if (typeof EventSource === 'undefined') return;
    const sse = new EventSource('/api/v1/fraud/reactive/stream');
    sse.onmessage = (e) => setLiveSseEvents((prev) => [e.data, ...prev].slice(0, 10));
    return () => sse.close();
  }, []);

  const filtered = useMemo(
    () => SAMPLE_ALERTS.filter((a) => a.score >= minScore && a.account.includes(deferredQuery.toUpperCase())),
    [deferredQuery, minScore]
  );

  return (
    <BankingShell pocNumber={5} pocTitle="Real-Time Fraud Detection & Risk Engine">
      <div style={{ display: 'flex', gap: 12, marginBottom: 12 }}>
        <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search account (useDeferredValue)..." />
        <button onClick={() => startTransition(() => setMinScore((s) => (s === 70 ? 85 : 70)))}>
          Toggle High Risk Filter ({minScore}+) {isPending ? '...' : ''}
        </button>
      </div>
      <p>Showing {filtered.length} alerts | Live WebFlux SSE Alerts: {liveSseEvents.length}</p>
      <ul>{filtered.slice(0, 15).map((a) => <li key={a.id}>{a.id} — {a.account} (Risk {a.score})</li>)}</ul>
    </BankingShell>
  );
}

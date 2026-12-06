import React, {
  useActionState,
  useCallback,
  useEffect,
  useEffectEvent,
  useOptimistic,
  useState,
  useSyncExternalStore,
  useTransition,
} from 'react';
import { BankingShell, useAxiosInterceptor } from '@banking/shared-kit';

const externalFeed = {
  listeners: new Set(),
  tick: 0,
  subscribe(cb) {
    externalFeed.listeners.add(cb);
    return () => externalFeed.listeners.delete(cb);
  },
  getSnapshot() { return externalFeed.tick; },
  bump() {
    externalFeed.tick += 1;
    externalFeed.listeners.forEach((l) => l());
  },
};

export function App() {
  const api = useAxiosInterceptor();
  const [payments, setPayments] = useState([]);
  const [reactiveQuote, setReactiveQuote] = useState(null);
  const [optimisticPayments, addOptimisticPayment] = useOptimistic(
    payments,
    (state, newTx) => [newTx, ...state]
  );
  const [isPendingTransition, startTransition] = useTransition();
  const feedTick = useSyncExternalStore(externalFeed.subscribe, externalFeed.getSnapshot);

  const onFeedHeartbeat = useEffectEvent((tick) => {
    console.debug('Payment stream heartbeat:', tick);
  });

  useEffect(() => {
    onFeedHeartbeat(feedTick);
  }, [feedTick]);

  useEffect(() => {
    if (typeof EventSource === 'undefined') return;
    const sse = new EventSource('/api/v1/payments/reactive/stream');
    sse.onmessage = () => externalFeed.bump();
    return () => sse.close();
  }, []);

  const fetchReactiveQuote = useCallback(async () => {
    try {
      const res = await api.get('/api/v1/payments/reactive/quote?sender=W-SENDER&amount=250');
      setReactiveQuote(`${res.data.status} via ${res.data.source}`);
    } catch {
      setReactiveQuote('ALLOW_FALLBACK (offline demo)');
    }
  }, [api]);

  const [, submitPayment, isSubmitting] = useActionState(async (_prev, fd) => {
    const amount = Number(fd.get('amount') || 100);
    const id = `PAY-${Date.now()}`;
    addOptimisticPayment({ id, amount, status: 'OPTIMISTIC_PENDING' });
    startTransition(() => {
      setPayments((prev) => [{ id, amount, status: 'SETTLED' }, ...prev]);
      externalFeed.bump();
    });
    try {
      await api.post('/api/v1/payments', {
        idempotencyKey: id,
        senderAccount: 'W-SENDER',
        receiverAccount: 'W-RECEIVER',
        amount,
        failLedger: false,
      });
    } catch {
      // Offline demo fallback
    }
    return null;
  }, null);

  return (
    <BankingShell pocNumber={2} pocTitle="Real-Time Payment & Transaction Platform">
      <p>Live Stream Heartbeat (useSyncExternalStore + WebFlux SSE): {feedTick} {isPendingTransition ? '(Updating...)' : ''}</p>
      <div style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
        <button type="button" onClick={fetchReactiveQuote}>Check WebClient Pre-Check Quote</button>
        {reactiveQuote && <span>Quote: <strong>{reactiveQuote}</strong></span>}
      </div>
      <form action={submitPayment} style={{ display: 'flex', gap: 8, marginBottom: 16 }}>
        <input name="amount" type="number" defaultValue={250} min={1} />
        <button type="submit" disabled={isSubmitting}>Send Instant Payment</button>
      </form>
      <ul>
        {optimisticPayments.map((p) => (
          <li key={p.id}>{p.id} — ${p.amount} [{p.status}]</li>
        ))}
      </ul>
    </BankingShell>
  );
}

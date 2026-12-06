import React, { useActionState, useEffect, useEffectEvent, useOptimistic, useState, useSyncExternalStore, useTransition } from 'react';
import { BankingShell, useAxiosInterceptor } from '@banking/shared-kit';

interface PaymentItem { id: string; amount: number; status: string; }

const externalFeed = {
  listeners: new Set<() => void>(),
  tick: 0,
  subscribe(cb: () => void) {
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
  const [payments, setPayments] = useState<PaymentItem[]>([]);
  const [optimisticPayments, addOptimisticPayment] = useOptimistic(
    payments,
    (state, newTx: PaymentItem) => [newTx, ...state]
  );
  const [isPendingTransition, startTransition] = useTransition();
  const feedTick = useSyncExternalStore(externalFeed.subscribe, externalFeed.getSnapshot);

  const onFeedHeartbeat = useEffectEvent((tick: number) => {
    console.debug('Payment stream heartbeat:', tick);
  });

  useEffect(() => {
    onFeedHeartbeat(feedTick);
  }, [feedTick]);

  const [, submitPayment, isSubmitting] = useActionState(async (_prev: null, fd: FormData) => {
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
      <p>Live Stream Heartbeat (useSyncExternalStore): {feedTick} {isPendingTransition ? '(Updating...)' : ''}</p>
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

import React, { useEffect, useEffectEvent, useLayoutEffect, useRef, useState, useSyncExternalStore } from 'react';
import { BankingShell } from '@banking/shared-kit';

const incidentExternalStore = {
  incidents: [{ id: 'INC-101', severity: 'P1_CRITICAL', status: 'CLOSED' }],
  listeners: new Set<() => void>(),
  subscribe(cb: () => void) {
    incidentExternalStore.listeners.add(cb);
    return () => incidentExternalStore.listeners.delete(cb);
  },
  getSnapshot() { return incidentExternalStore.incidents; },
  trigger(severity: string) {
    incidentExternalStore.incidents = [
      { id: `INC-${Date.now()}`, severity, status: 'RECOVERING' },
      ...incidentExternalStore.incidents,
    ];
    incidentExternalStore.listeners.forEach((l) => l());
  },
};

export function App() {
  const incidents = useSyncExternalStore(incidentExternalStore.subscribe, incidentExternalStore.getSnapshot);
  const boxRef = useRef<HTMLDivElement>(null);
  const [height, setHeight] = useState(0);

  const onIncidentCountChange = useEffectEvent((count: number) => {
    console.debug('Active ITSM incidents:', count);
  });

  useLayoutEffect(() => {
    if (boxRef.current) setHeight(boxRef.current.getBoundingClientRect().height);
  }, [incidents.length]);

  useEffect(() => {
    onIncidentCountChange(incidents.length);
  }, [incidents.length]);

  return (
    <BankingShell pocNumber={6} pocTitle="ITSM Automation & AIOps Platform">
      <div ref={boxRef}>
        <p>Incident Timeline Height (useLayoutEffect): {Math.round(height)}px</p>
        <button onClick={() => incidentExternalStore.trigger('P1_CRITICAL')}>Simulate HTTP 500 Alert</button>
        <ul>{incidents.map((i) => <li key={i.id}>{i.id} [{i.severity}] — {i.status}</li>)}</ul>
      </div>
    </BankingShell>
  );
}

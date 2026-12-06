import React, { forwardRef, useCallback, useEffect, useImperativeHandle, useRef, useState } from 'react';
import { BankingShell, useAxiosInterceptor } from '@banking/shared-kit';

const XmlInspector = forwardRef(({ xml }, ref) => {
  const [valid, setValid] = useState(null);
  useImperativeHandle(ref, () => ({
    validateXml: () => {
      const ok = xml.trim().startsWith('<') && !xml.includes('<malformed>');
      setValid(ok);
      return ok;
    },
  }));
  return <p>XML Validation Status: {valid === null ? 'Not Checked' : valid ? 'VALID' : 'MALFORMED -> DLQ'}</p>;
});

export function App() {
  const api = useAxiosInterceptor();
  const [xml, setXml] = useState('<swift>MT103</swift>');
  const [dispatchStatus, setDispatchStatus] = useState('Idle');
  const inspectorRef = useRef(null);

  useEffect(() => {
    if (typeof EventSource === 'undefined') return;
    const sse = new EventSource('/api/v1/integration/reactive/stream');
    sse.onmessage = (e) => setDispatchStatus(`SSE Ack: ${e.data}`);
    return () => sse.close();
  }, []);

  const triggerReactiveDispatch = useCallback(async () => {
    const ok = inspectorRef.current?.validateXml();
    if (!ok) {
      setDispatchStatus('Blocked malformed XML before WebClient dispatch');
      return;
    }
    try {
      const res = await api.post('/api/v1/integration/reactive/dispatch', {
        partnerCode: 'SWIFT',
        format: 'XML',
        payload: xml,
      });
      setDispatchStatus(`${res.data.status} (${res.data.channel})`);
    } catch {
      setDispatchStatus('QUEUED_DLQ_FALLBACK (offline demo)');
    }
  }, [api, xml]);

  return (
    <BankingShell pocNumber={3} pocTitle="Enterprise Integration & Core Banking Middleware">
      <textarea value={xml} onChange={(e) => setXml(e.target.value)} rows={4} cols={50} />
      <div style={{ display: 'flex', gap: 8, marginTop: 8 }}>
        <button type="button" onClick={() => inspectorRef.current?.validateXml()}>Validate Camel Route Payload</button>
        <button type="button" onClick={triggerReactiveDispatch}>Dispatch via WebFlux WebClient</button>
      </div>
      <XmlInspector ref={inspectorRef} xml={xml} />
      <p>Reactive Dispatch Status: <strong>{dispatchStatus}</strong></p>
    </BankingShell>
  );
}

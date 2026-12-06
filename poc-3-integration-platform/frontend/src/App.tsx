import React, { useImperativeHandle, useRef, useState } from 'react';
import { BankingShell } from '@banking/shared-kit';

export interface XmlValidatorHandle { validateXml: () => boolean; }

const XmlInspector = React.forwardRef<XmlValidatorHandle, { xml: string }>(({ xml }, ref) => {
  const [valid, setValid] = useState<boolean | null>(null);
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
  const [xml, setXml] = useState('<swift>MT103</swift>');
  const inspectorRef = useRef<XmlValidatorHandle>(null);

  return (
    <BankingShell pocNumber={3} pocTitle="Enterprise Integration & Core Banking Middleware">
      <textarea value={xml} onChange={(e) => setXml(e.target.value)} rows={4} cols={50} />
      <br />
      <button onClick={() => inspectorRef.current?.validateXml()}>Validate Camel Route Payload</button>
      <XmlInspector ref={inspectorRef} xml={xml} />
    </BankingShell>
  );
}

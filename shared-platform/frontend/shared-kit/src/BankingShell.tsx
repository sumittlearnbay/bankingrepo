import React, { useId } from 'react';
import { useAuth, useBankingThemeStyle, useOAuth2 } from './hooks';
import { useSagaStore } from './stores';

export interface BankingShellProps {
  pocTitle: string;
  pocNumber: number;
  children: React.ReactNode;
}

export const BankingShell: React.FC<BankingShellProps> = ({ pocTitle, pocNumber, children }) => {
  const headingId = useId();
  const { username, roles, isAuthenticated } = useAuth();
  const { demoLogin, logout } = useOAuth2();
  const sagas = useSagaStore((s) => Object.values(s.sagas));

  useBankingThemeStyle(`
    .banking-shell { font-family: system-ui, sans-serif; margin: 0 auto; max-width: 1200px; padding: 16px; }
    .banking-header { display: flex; justify-content: space-between; align-items: center; border-bottom: 1px solid #e2e8f0; padding-bottom: 12px; margin-bottom: 20px; }
    .banking-badge { background: #0f172a; color: #fff; padding: 4px 10px; border-radius: 6px; font-size: 12px; }
  `);

  return (
    <div className="banking-shell" aria-labelledby={headingId}>
      <header className="banking-header">
        <div>
          <span className="banking-badge">POC {pocNumber}</span>
          <h1 id={headingId} style={{ margin: '6px 0 0' }}>{pocTitle}</h1>
        </div>
        <div>
          {isAuthenticated ? (
            <span>
              Signed in as <strong>{username}</strong> ({roles.join(', ')})
              <button onClick={logout} style={{ marginLeft: 10 }}>Logout</button>
            </span>
          ) : (
            <button onClick={() => demoLogin('alice.customer', ['CUSTOMER', 'OPERATOR', 'FRAUD_ANALYST'])}>
              Sign in (Keycloak Demo)
            </button>
          )}
        </div>
      </header>
      <main>{children}</main>
      <section style={{ marginTop: 28, borderTop: '1px solid #e2e8f0', paddingTop: 12 }}>
        <h3>Shared Saga Execution Timeline ({sagas.length})</h3>
        <ul>
          {sagas.map((s) => (
            <li key={s.sagaId}>
              <strong>{s.sagaType}</strong> [{s.status}] — {s.steps.join(' -> ')}
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
};

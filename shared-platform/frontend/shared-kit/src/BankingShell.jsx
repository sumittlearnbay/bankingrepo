import React, { Suspense, lazy, useId } from 'react';
import { sanitizeSafeUrl, useAuth, useBankingThemeStyle, useOAuth2 } from './hooks';
import { useSagaStore } from './stores';

export class BankingErrorBoundary extends React.Component {
  constructor(props) {
    super(props);
    this.state = { hasError: false, message: '' };
  }

  static getDerivedStateFromError(error) {
    return { hasError: true, message: error?.message || 'Unexpected rendering error' };
  }

  componentDidCatch(error, info) {
    if (this.props.onError) {
      this.props.onError(error, info);
    }
  }

  render() {
    if (this.state.hasError) {
      return (
        <div role="alert" style={{ padding: 14, border: '1px solid #ef4444', borderRadius: 6, color: '#991b1b' }}>
          <strong>Panel Recovery Mode:</strong> {this.state.message}
          <button
            type="button"
            onClick={() => this.setState({ hasError: false, message: '' })}
            style={{ marginLeft: 10 }}
          >
            Retry
          </button>
        </div>
      );
    }
    return this.props.children;
  }
}

function SagaTimelinePanel({ sagas }) {
  return (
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
  );
}

const LazySagaTimeline = lazy(() => Promise.resolve({ default: SagaTimelinePanel }));

export function BankingShell({ pocTitle, pocNumber, docsUrl = 'https://github.com/sumittlearnbay/bankingrepo', children }) {
  const headingId = useId();
  const { username, roles, isAuthenticated } = useAuth();
  const { demoLogin, logout } = useOAuth2();
  const sagas = useSagaStore((s) => Object.values(s.sagas));
  const safeDocsHref = sanitizeSafeUrl(docsUrl, '#');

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
          <a href={safeDocsHref} target="_blank" rel="noopener noreferrer" style={{ marginRight: 12 }}>
            Docs
          </a>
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
      <BankingErrorBoundary>
        <main>{children}</main>
        <Suspense fallback={<p>Loading Saga timeline...</p>}>
          <LazySagaTimeline sagas={sagas} />
        </Suspense>
      </BankingErrorBoundary>
    </div>
  );
}

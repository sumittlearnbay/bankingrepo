import { create } from 'zustand';
import { combine, devtools, persist, redux, subscribeWithSelector } from 'zustand/middleware';
import { immer } from 'zustand/middleware/immer';

export interface AuthState {
  username: string | null;
  roles: string[];
  accessToken: string | null;
  isAuthenticated: boolean;
  setSession: (username: string, roles: string[], accessToken: string) => void;
  clearSession: () => void;
}

// Demonstrates: persist + devtools + subscribeWithSelector
export const useAuthStore = create<AuthState>()(
  devtools(
    subscribeWithSelector(
      persist(
        (set) => ({
          username: null,
          roles: [],
          accessToken: null,
          isAuthenticated: false,
          setSession: (username, roles, accessToken) =>
            set({ username, roles, accessToken, isAuthenticated: true }, false, 'auth/setSession'),
          clearSession: () =>
            set({ username: null, roles: [], accessToken: null, isAuthenticated: false }, false, 'auth/clearSession'),
        }),
        { name: 'banking-auth-storage', partialize: (s) => ({ username: s.username, roles: s.roles }) }
      )
    ),
    { name: 'BankingAuthStore' }
  )
);

export interface SagaTimelineEntry {
  sagaId: string;
  sagaType: string;
  status: 'STARTED' | 'IN_PROGRESS' | 'COMPENSATING' | 'COMPENSATED' | 'COMPLETED' | 'FAILED_DLQ';
  steps: string[];
}

// Demonstrates: immer + devtools + combine
export const useSagaStore = create(
  devtools(
    immer(
      combine(
        { sagas: {} as Record<string, SagaTimelineEntry> },
        (set) => ({
          upsertSaga: (entry: SagaTimelineEntry) =>
            set((draft) => {
              draft.sagas[entry.sagaId] = entry;
            }, false, 'saga/upsert'),
          appendStep: (sagaId: string, step: string) =>
            set((draft) => {
              if (draft.sagas[sagaId]) {
                draft.sagas[sagaId].steps.push(step);
              }
            }, false, 'saga/appendStep'),
        })
      )
    ),
    { name: 'SagaTrackerStore' }
  )
);

type AuditAction =
  | { type: 'AUDIT_APPEND'; payload: { id: string; message: string; level: 'INFO' | 'WARN' | 'ERROR' } }
  | { type: 'AUDIT_CLEAR' };

interface AuditState {
  entries: Array<{ id: string; message: string; level: 'INFO' | 'WARN' | 'ERROR' }>;
}

const auditReducer = (state: AuditState, action: AuditAction): AuditState => {
  switch (action.type) {
    case 'AUDIT_APPEND':
      return { entries: [action.payload, ...state.entries].slice(0, 100) };
    case 'AUDIT_CLEAR':
      return { entries: [] };
    default:
      return state;
  }
};

// Demonstrates: redux + devtools middleware
export const useAuditEventStore = create(
  devtools(redux(auditReducer, { entries: [] }), { name: 'AuditEventStore' })
);

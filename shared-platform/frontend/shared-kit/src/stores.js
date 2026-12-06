import { create } from 'zustand';
import { combine, devtools, persist, redux, subscribeWithSelector } from 'zustand/middleware';
import { immer } from 'zustand/middleware/immer';

// Demonstrates: persist + devtools + subscribeWithSelector
export const useAuthStore = create(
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

// Demonstrates: immer + devtools + combine
export const useSagaStore = create(
  devtools(
    immer(
      combine(
        { sagas: {} },
        (set) => ({
          upsertSaga: (entry) =>
            set((draft) => {
              draft.sagas[entry.sagaId] = entry;
            }, false, 'saga/upsert'),
          appendStep: (sagaId, step) =>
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

const auditReducer = (state, action) => {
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

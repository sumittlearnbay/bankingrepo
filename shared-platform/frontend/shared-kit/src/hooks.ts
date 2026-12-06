import axios, { AxiosInstance } from 'axios';
import {
  createContext,
  useCallback,
  useContext,
  useDebugValue,
  useEffect,
  useInsertionEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { SagaTimelineEntry, useAuthStore, useSagaStore } from './stores';

export interface AuthContextValue {
  gatewayUrl: string;
  keycloakUrl: string;
  realm: string;
}

export const BankingAuthContext = createContext<AuthContextValue>({
  gatewayUrl: 'http://localhost:8080',
  keycloakUrl: 'http://localhost:8180',
  realm: 'enterprise-banking',
});

export function useAuth() {
  const { username, roles, accessToken, isAuthenticated, setSession, clearSession } = useAuthStore();
  useDebugValue(isAuthenticated ? `User:${username}` : 'Anonymous');
  return { username, roles, accessToken, isAuthenticated, setSession, clearSession };
}

export function useJwt() {
  const { accessToken } = useAuth();
  return useMemo(() => {
    if (!accessToken) return null;
    try {
      const payload = accessToken.split('.')[1];
      return JSON.parse(atob(payload)) as Record<string, unknown>;
    } catch {
      return null;
    }
  }, [accessToken]);
}

export function useOAuth2() {
  const ctx = useContext(BankingAuthContext);
  const { setSession, clearSession } = useAuth();
  const loginPkceRedirect = useCallback(() => {
    const authUrl = `${ctx.keycloakUrl}/realms/${ctx.realm}/protocol/openid-connect/auth?client_id=banking-frontend&response_type=code&scope=openid`;
    return authUrl;
  }, [ctx]);
  const demoLogin = useCallback(
    (username: string, roles: string[]) => setSession(username, roles, 'demo.jwt.token'),
    [setSession]
  );
  return { loginPkceRedirect, demoLogin, logout: clearSession };
}

export function useAxiosInterceptor(): AxiosInstance {
  const ctx = useContext(BankingAuthContext);
  const token = useAuthStore((s) => s.accessToken);
  const instance = useMemo(() => axios.create({ baseURL: ctx.gatewayUrl }), [ctx.gatewayUrl]);

  useEffect(() => {
    const id = instance.interceptors.request.use((config) => {
      if (token) {
        config.headers.Authorization = `Bearer ${token}`;
      }
      return config;
    });
    return () => instance.interceptors.request.eject(id);
  }, [instance, token]);

  return instance;
}

export function useApi<T>(url: string) {
  const client = useAxiosInterceptor();
  const [data, setData] = useState<T | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const fetchNow = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await client.get<T>(url);
      setData(res.data);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Request failed');
    } finally {
      setLoading(false);
    }
  }, [client, url]);

  return { data, loading, error, refetch: fetchNow };
}

export function useWebSocket<T>(wsUrl: string) {
  const [messages, setMessages] = useState<T[]>([]);
  const wsRef = useRef<WebSocket | null>(null);

  useEffect(() => {
    if (!wsUrl || typeof WebSocket === 'undefined') return;
    const ws = new WebSocket(wsUrl);
    wsRef.current = ws;
    ws.onmessage = (evt) => {
      try {
        setMessages((prev) => [JSON.parse(evt.data) as T, ...prev].slice(0, 50));
      } catch {
        // ignore non-json frames
      }
    };
    return () => ws.close();
  }, [wsUrl]);

  return { messages, socket: wsRef };
}

export function useKafkaEvents<T>(topic: string, wsUrl = '') {
  const { messages } = useWebSocket<T>(wsUrl);
  useDebugValue(`KafkaTopic:${topic}(${messages.length})`);
  return { topic, events: messages };
}

export function useAccount(accountId: string) {
  return useApi<{ accountId: string; status: string; balance: number }>(`/api/v1/accounts/${accountId}`);
}

export function useTransaction(txId: string) {
  return useApi<{ transactionId: string; status: string; amount: number }>(`/api/v1/transactions/${txId}`);
}

export function useSagaStatus(sagaId: string): SagaTimelineEntry | undefined {
  const saga = useSagaStore((s) => s.sagas[sagaId]);
  useDebugValue(saga ? `${saga.sagaType}:${saga.status}` : 'None');
  return saga;
}

export function useIncident(incidentId: string) {
  return useApi<{ incidentId: string; severity: string; status: string }>(`/api/v1/incidents/${incidentId}`);
}

export function useFraudAlerts() {
  return useApi<Array<{ alertId: string; riskScore: number; accountId: string }>>('/api/v1/fraud/alerts');
}

export function useDebounce<T>(value: T, delayMs: number): T {
  const [debounced, setDebounced] = useState(value);
  useDebugValue(debounced);
  useEffect(() => {
    const timer = setTimeout(() => setDebounced(value), delayMs);
    return () => clearTimeout(timer);
  }, [value, delayMs]);
  return debounced;
}

export function usePagination(initialPage = 1, pageSize = 10) {
  const [page, setPage] = useState(initialPage);
  const nextPage = useCallback(() => setPage((p) => p + 1), []);
  const prevPage = useCallback(() => setPage((p) => Math.max(1, p - 1)), []);
  return { page, pageSize, setPage, nextPage, prevPage };
}

export function usePermissions(requiredRole: string): boolean {
  const { roles } = useAuth();
  return useMemo(() => roles.includes(requiredRole) || roles.includes('ADMIN'), [roles, requiredRole]);
}

export function useBankingThemeStyle(cssText: string) {
  useInsertionEffect(() => {
    if (typeof document === 'undefined') return;
    const style = document.createElement('style');
    style.setAttribute('data-banking-theme', 'true');
    style.textContent = cssText;
    document.head.appendChild(style);
    return () => {
      document.head.removeChild(style);
    };
  }, [cssText]);
}

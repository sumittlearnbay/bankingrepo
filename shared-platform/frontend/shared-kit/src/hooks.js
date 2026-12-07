import axios from 'axios';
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
import { useAuthStore, useSagaStore } from './stores';

export const BankingAuthContext = createContext({
  gatewayUrl: 'http://localhost:8080',
  keycloakUrl: 'http://localhost:8180',
  realm: 'enterprise-banking',
  onRefreshToken: null,
});

// Single-flight mutex so concurrent 401 responses share one refresh request cleanly
let inFlightRefreshPromise = null;

export function refreshAccessTokenSingleFlight(refreshFn) {
  if (!refreshFn) return Promise.resolve(null);
  if (!inFlightRefreshPromise) {
    inFlightRefreshPromise = Promise.resolve()
      .then(() => refreshFn())
      .finally(() => {
        inFlightRefreshPromise = null;
      });
  }
  return inFlightRefreshPromise;
}

// XSS guard for dynamic URLs rendered into links
export function sanitizeSafeUrl(rawUrl, fallback = '#') {
  if (!rawUrl || typeof rawUrl !== 'string') return fallback;
  try {
    const parsed = new URL(rawUrl, 'http://localhost');
    return parsed.protocol === 'http:' || parsed.protocol === 'https:' ? rawUrl : fallback;
  } catch {
    return fallback;
  }
}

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
      return JSON.parse(atob(payload));
    } catch {
      return null;
    }
  }, [accessToken]);
}

export function useOAuth2() {
  const ctx = useContext(BankingAuthContext);
  const { setSession, clearSession } = useAuth();
  const loginPkceRedirect = useCallback(() => {
    return `${ctx.keycloakUrl}/realms/${ctx.realm}/protocol/openid-connect/auth?client_id=banking-frontend&response_type=code&scope=openid`;
  }, [ctx]);
  const demoLogin = useCallback(
    (username, roles) => setSession(username, roles, 'demo.jwt.token'),
    [setSession]
  );
  return { loginPkceRedirect, demoLogin, logout: clearSession };
}

export function useAxiosInterceptor() {
  const ctx = useContext(BankingAuthContext);
  const token = useAuthStore((s) => s.accessToken);
  const instance = useMemo(() => axios.create({ baseURL: ctx.gatewayUrl }), [ctx.gatewayUrl]);

  useEffect(() => {
    const reqId = instance.interceptors.request.use((config) => {
      if (token) {
        config.headers.Authorization = `Bearer ${token}`;
      }
      return config;
    });
    const resId = instance.interceptors.response.use(
      (res) => res,
      async (error) => {
        const original = error?.config;
        if (error?.response?.status === 401 && original && !original._retried && ctx.onRefreshToken) {
          original._retried = true;
          const nextToken = await refreshAccessTokenSingleFlight(ctx.onRefreshToken);
          if (nextToken) {
            original.headers.Authorization = `Bearer ${nextToken}`;
            return instance(original);
          }
        }
        return Promise.reject(error);
      }
    );
    return () => {
      instance.interceptors.request.eject(reqId);
      instance.interceptors.response.eject(resId);
    };
  }, [instance, token, ctx.onRefreshToken]);

  return instance;
}

export function useApi(url) {
  const client = useAxiosInterceptor();
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const abortRef = useRef(null);

  const fetchNow = useCallback(async () => {
    if (abortRef.current) {
      abortRef.current.abort();
    }
    const controller = new AbortController();
    abortRef.current = controller;
    setLoading(true);
    setError(null);
    try {
      const res = await client.get(url, { signal: controller.signal });
      setData(res.data);
    } catch (e) {
      if (!axios.isCancel(e) && e?.name !== 'CanceledError') {
        setError(e instanceof Error ? e.message : 'Request failed');
      }
    } finally {
      if (abortRef.current === controller) {
        setLoading(false);
      }
    }
  }, [client, url]);

  useEffect(() => {
    return () => abortRef.current?.abort();
  }, [url]);

  return { data, loading, error, refetch: fetchNow };
}

export function useWebSocket(wsUrl) {
  const [messages, setMessages] = useState([]);
  const wsRef = useRef(null);

  useEffect(() => {
    if (!wsUrl || typeof WebSocket === 'undefined') return;
    const ws = new WebSocket(wsUrl);
    wsRef.current = ws;
    ws.onmessage = (evt) => {
      try {
        setMessages((prev) => [JSON.parse(evt.data), ...prev].slice(0, 50));
      } catch {
        // ignore non-json frames
      }
    };
    return () => ws.close();
  }, [wsUrl]);

  return { messages, socket: wsRef };
}

export function useKafkaEvents(topic, wsUrl = '') {
  const { messages } = useWebSocket(wsUrl);
  useDebugValue(`KafkaTopic:${topic}(${messages.length})`);
  return { topic, events: messages };
}

export function useAccount(accountId) {
  return useApi(`/api/v1/accounts/${accountId}`);
}

export function useTransaction(txId) {
  return useApi(`/api/v1/transactions/${txId}`);
}

export function useSagaStatus(sagaId) {
  const saga = useSagaStore((s) => s.sagas[sagaId]);
  useDebugValue(saga ? `${saga.sagaType}:${saga.status}` : 'None');
  return saga;
}

export function useIncident(incidentId) {
  return useApi(`/api/v1/incidents/${incidentId}`);
}

export function useFraudAlerts() {
  return useApi('/api/v1/fraud/alerts');
}

export function useDebounce(value, delayMs) {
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

export function usePermissions(requiredRole) {
  const { roles } = useAuth();
  return useMemo(() => roles.includes(requiredRole) || roles.includes('ADMIN'), [roles, requiredRole]);
}

export function useBankingThemeStyle(cssText) {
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

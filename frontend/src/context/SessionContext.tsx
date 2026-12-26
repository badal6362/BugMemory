import * as React from "react";
import { bugMemoryApi } from "@/api/client";
import {
  ApiHttpError,
  type AuthUser,
  type InMemorySearchHistoryEntry,
} from "@/api/types";

interface SessionContextValue {
  user: AuthUser | null;
  loadingUser: boolean;
  sessionExpired: boolean;
  offline: boolean;
  rateLimitSecondsRemaining: number | null;
  secondsUntilIdleTimeout: number;
  historyOptIn: boolean;
  history: InMemorySearchHistoryEntry[];
  activeTrace: string;
  setActiveTrace: (trace: string) => void;
  selectedRepo: string;
  setSelectedRepo: (repo: string) => void;
  setHistoryOptIn: (enabled: boolean) => void;
  addHistoryEntry: (entry: InMemorySearchHistoryEntry) => void;
  clearHistory: () => void;
  refreshSession: () => Promise<void>;
  touchActivity: () => void;
  notifyHttpError: (err: unknown) => void;
  logout: () => Promise<void>;
}

const SessionContext = React.createContext<SessionContextValue | null>(null);

export function SessionProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = React.useState<AuthUser | null>(null);
  const [loadingUser, setLoadingUser] = React.useState(true);
  const [sessionExpired, setSessionExpired] = React.useState(false);
  const [offline, setOffline] = React.useState(
    typeof navigator !== "undefined" ? navigator.onLine === false : false
  );
  const [rateLimitSecondsRemaining, setRateLimitSecondsRemaining] = React.useState<number | null>(null);
  const [secondsUntilIdleTimeout, setSecondsUntilIdleTimeout] = React.useState(1800);
  const [historyOptIn, setHistoryOptInState] = React.useState(false);
  const [history, setHistory] = React.useState<InMemorySearchHistoryEntry[]>([]);
  const [activeTrace, setActiveTrace] = React.useState("");
  const [selectedRepo, setSelectedRepo] = React.useState("");

  const refreshSession = React.useCallback(async () => {
    setLoadingUser(true);
    try {
      const me = await bugMemoryApi.getMe();
      setUser(me);
      setSessionExpired(false);
      setSecondsUntilIdleTimeout(me.sessionExpiresInSeconds || 1800);
    } catch (err) {
      setUser(null);
      if (err instanceof ApiHttpError && err.status === 401) {
        setSessionExpired(true);
      }
    } finally {
      setLoadingUser(false);
    }
  }, []);

  React.useEffect(() => {
    void refreshSession();
  }, [refreshSession]);

  React.useEffect(() => {
    const onOnline = () => setOffline(false);
    const onOffline = () => setOffline(true);
    window.addEventListener("online", onOnline);
    window.addEventListener("offline", onOffline);
    return () => {
      window.removeEventListener("online", onOnline);
      window.removeEventListener("offline", onOffline);
    };
  }, []);

  React.useEffect(() => {
    const id = window.setInterval(() => {
      setRateLimitSecondsRemaining((prev) => {
        if (prev === null || prev <= 1) return null;
        return prev - 1;
      });
      setSecondsUntilIdleTimeout((prev) => {
        if (!user) return prev;
        if (prev <= 1) {
          setSessionExpired(true);
          return 0;
        }
        return prev - 1;
      });
    }, 1000);
    return () => window.clearInterval(id);
  }, [user]);

  const touchActivity = React.useCallback(() => {
    if (user) {
      setSecondsUntilIdleTimeout(user.sessionExpiresInSeconds || 1800);
    }
  }, [user]);

  const notifyHttpError = React.useCallback((err: unknown) => {
    if (err instanceof ApiHttpError) {
      if (err.status === 401) {
        setSessionExpired(true);
        setUser(null);
      } else if (err.status === 429) {
        setRateLimitSecondsRemaining(err.retryAfterSeconds ?? 30);
      } else if (err.status === 0) {
        setOffline(true);
      }
    }
  }, []);

  const setHistoryOptIn = React.useCallback((enabled: boolean) => {
    setHistoryOptInState(enabled);
    if (!enabled) {
      setHistory([]);
    }
  }, []);

  const addHistoryEntry = React.useCallback(
    (entry: InMemorySearchHistoryEntry) => {
      if (!historyOptIn) return;
      setHistory((prev) => [entry, ...prev.slice(0, 19)]);
    },
    [historyOptIn]
  );

  const clearHistory = React.useCallback(() => {
    setHistory([]);
  }, []);

  const logout = React.useCallback(async () => {
    await bugMemoryApi.logout();
    setUser(null);
    setHistory([]);
    setActiveTrace("");
    setSessionExpired(false);
  }, []);

  const value = React.useMemo(
    () => ({
      user,
      loadingUser,
      sessionExpired,
      offline,
      rateLimitSecondsRemaining,
      secondsUntilIdleTimeout,
      historyOptIn,
      history,
      activeTrace,
      setActiveTrace,
      selectedRepo,
      setSelectedRepo,
      setHistoryOptIn,
      addHistoryEntry,
      clearHistory,
      refreshSession,
      touchActivity,
      notifyHttpError,
      logout,
    }),
    [
      user,
      loadingUser,
      sessionExpired,
      offline,
      rateLimitSecondsRemaining,
      secondsUntilIdleTimeout,
      historyOptIn,
      history,
      activeTrace,
      selectedRepo,
      setHistoryOptIn,
      addHistoryEntry,
      clearHistory,
      refreshSession,
      touchActivity,
      notifyHttpError,
      logout,
    ]
  );

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionContextValue {
  const ctx = React.useContext(SessionContext);
  if (!ctx) {
    throw new Error("useSession must be used inside SessionProvider");
  }
  return ctx;
}

export function useOptionalSession(): SessionContextValue | null {
  return React.useContext(SessionContext);
}

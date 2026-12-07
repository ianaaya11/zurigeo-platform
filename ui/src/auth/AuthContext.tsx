import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, configureClient } from '../api/client';
import type { Role } from '../api/types';
import { expiryOf, isExpired, loadSession, saveSession, type Session } from './session';

interface AuthState {
  session: Session | null;
  signIn: (username: string, role: Role) => Promise<void>;
  signOut: () => void;
}

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(loadSession);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const qc = useQueryClient();

  const signOut = useCallback(() => {
    saveSession(null);
    setSession(null);
    qc.clear();
  }, [qc]);

  // The client reads the token through a ref, so it always sees the current one.
  configureClient(() => sessionRef.current?.token ?? null, signOut);

  const signIn = useCallback(async (username: string, role: Role) => {
    const res = await api<{ token: string; role: Role }>('/dev/token', {
      method: 'POST',
      json: { username, role },
    });
    const s: Session = { token: res.token, username, role: res.role, expiresAt: expiryOf(res.token) };
    saveSession(s);
    setSession(s);
  }, []);

  // Sign out when the token expires, rather than on the first rejected request.
  useEffect(() => {
    if (!session) return;
    if (isExpired(session)) {
      signOut();
      return;
    }
    const t = window.setTimeout(signOut, Math.min(session.expiresAt * 1000 - Date.now(), 2 ** 31 - 1));
    return () => window.clearTimeout(t);
  }, [session, signOut]);

  const value = useMemo(() => ({ session, signIn, signOut }), [session, signIn, signOut]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth outside AuthProvider');
  return ctx;
}

/** For components that only render when signed in. */
export function useSession(): Session {
  const { session } = useAuth();
  if (!session) throw new Error('useSession without a session');
  return session;
}

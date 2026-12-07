import type { Role } from '../api/types';

export interface Session {
  token: string;
  username: string;
  role: Role;
  /** Epoch seconds, from the JWT's exp claim. */
  expiresAt: number;
}

const KEY = 'zurigeo.session';

/** Reads the exp claim without verifying the token: the server verifies; this only drives sign-out. */
export function expiryOf(token: string): number {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const exp = JSON.parse(atob(payload)).exp;
    return typeof exp === 'number' ? exp : 0;
  } catch {
    return 0;
  }
}

export function isExpired(s: Session, nowMs = Date.now()): boolean {
  return s.expiresAt * 1000 <= nowMs;
}

// sessionStorage, not localStorage: the token dies with the tab.
export function loadSession(): Session | null {
  const raw = sessionStorage.getItem(KEY);
  if (!raw) return null;
  try {
    const s = JSON.parse(raw) as Session;
    return isExpired(s) ? null : s;
  } catch {
    return null;
  }
}

export function saveSession(s: Session | null): void {
  if (s) sessionStorage.setItem(KEY, JSON.stringify(s));
  else sessionStorage.removeItem(KEY);
}

const RANK: Record<Role, number> = { OFFICER: 0, ANALYST: 1, ADMIN: 2 };

export function atLeast(role: Role, required: Role): boolean {
  return RANK[role] >= RANK[required];
}

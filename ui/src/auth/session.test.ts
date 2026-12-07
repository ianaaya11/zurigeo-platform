import { describe, expect, it } from 'vitest';
import { atLeast, expiryOf, isExpired } from './session';

const b64url = (o: object) => btoa(JSON.stringify(o)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

describe('session', () => {
  it('reads exp from a JWT payload', () => {
    expect(expiryOf(`x.${b64url({ sub: 'kofi', exp: 1796699083 })}.y`)).toBe(1796699083);
  });

  it('treats an unreadable token as already expired', () => {
    expect(expiryOf('not-a-jwt')).toBe(0);
    expect(isExpired({ token: 't', username: 'u', role: 'ADMIN', expiresAt: 0 })).toBe(true);
  });

  it('ranks roles', () => {
    expect(atLeast('ADMIN', 'ANALYST')).toBe(true);
    expect(atLeast('ANALYST', 'ANALYST')).toBe(true);
    expect(atLeast('OFFICER', 'ANALYST')).toBe(false);
  });
});

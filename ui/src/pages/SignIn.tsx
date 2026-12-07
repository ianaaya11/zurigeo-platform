import { useState } from 'react';
import type { Role } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { Logo } from '../components/icons';

const PERSONAS: { username: string; role: Role; desc: string }[] = [
  { username: 'adwoa', role: 'ADMIN', desc: 'Assigns cases, manages the zone register' },
  { username: 'kofi', role: 'ANALYST', desc: 'Triages alerts, opens and verifies cases' },
  { username: 'ama', role: 'OFFICER', desc: 'Works the cases assigned to them' },
];

/**
 * Development sign-in. POST /dev/token only exists in the local profile; a real deployment puts an
 * identity provider in front and this page is replaced by its redirect.
 */
export function SignIn() {
  const { signIn } = useAuth();
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const go = async (username: string, role: Role) => {
    setBusy(true);
    setError(null);
    try {
      await signIn(username, role);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
      setBusy(false);
    }
  };

  return (
    <div className="signin">
      <div className="signin-card">
        <div className="signin-head">
          <Logo size={36} />
          <div>
            <h1>ZuriGeo enforcement console</h1>
            <div className="label">Galamsey · IUU fishing</div>
          </div>
        </div>
        <div className="signin-body">
          <div className="label">Sign in as</div>
          {PERSONAS.map((p) => (
            <button key={p.username} type="button" className="persona" disabled={busy} onClick={() => go(p.username, p.role)}>
              <span>
                <div className="name">{p.username}</div>
                <div className="desc">{p.desc}</div>
              </span>
              <span className="tag">{p.role}</span>
            </button>
          ))}
          <div className="devnote">
            Development sign-in: tokens come from <span className="mono">POST /dev/token</span>, which exists only in the
            local profile.
          </div>
          {error && <div className="error">{error}</div>}
        </div>
      </div>
    </div>
  );
}

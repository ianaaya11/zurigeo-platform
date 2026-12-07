import { useEffect, useState } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router';
import { useAuth, useSession } from '../auth/AuthContext';
import { useLive } from '../api/live';
import { BoardIcon, ExitIcon, LayersIcon, Logo, RadarIcon } from './icons';
import { Seg } from './Seg';
import { useDomain } from './useDomain';

const TITLES: Record<string, string> = { '/': 'Operations', '/cases': 'Case board', '/zones': 'Zone register' };

export function Shell() {
  const session = useSession();
  const { signOut } = useAuth();
  const { pathname, search } = useLocation();
  const [domain, setDomain] = useDomain();

  return (
    <div className="shell">
      <nav className="rail" aria-label="Main">
        <div className="rail-logo">
          <Logo />
        </div>
        {/* Keep the domain filter when switching views. */}
        <NavLink to={{ pathname: '/', search }} end title="Operations" aria-label="Operations">
          <RadarIcon />
        </NavLink>
        <NavLink to={{ pathname: '/cases', search }} title="Case board" aria-label="Case board">
          <BoardIcon />
        </NavLink>
        <NavLink to={{ pathname: '/zones', search }} title="Zone register" aria-label="Zone register">
          <LayersIcon />
        </NavLink>
        <div className="rail-spacer" />
        <button type="button" className="btn ghost" onClick={signOut} title="Sign out" aria-label="Sign out">
          <ExitIcon />
        </button>
      </nav>

      <header className="statusbar">
        <span className="crumb">
          ZuriGeo / <b>{TITLES[pathname] ?? ''}</b>
        </span>
        <Seg
          label="Domain"
          value={domain}
          onChange={setDomain}
          options={[
            { value: undefined, text: 'ALL' },
            { value: 'MINING', text: 'MINING' },
            { value: 'FISHING', text: 'FISHING' },
          ]}
        />
        <span className="grow" />
        <FeedIndicator />
        <Clock />
        <div className="operator">
          <span className="who">{session.username}</span>
          <span className="tag">{session.role}</span>
        </div>
      </header>

      <main className="main">
        <Outlet />
      </main>
    </div>
  );
}

function FeedIndicator() {
  const { state } = useLive();
  const text = state === 'live' ? 'LIVE' : state === 'reconnecting' ? 'RECONNECTING' : 'CONNECTING';
  return (
    <span className={`feed ${state}`} role="status" title="Server-sent events from /api/alerts/stream">
      <span className="feed-dot" />
      {text}
    </span>
  );
}

function Clock() {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const t = window.setInterval(() => setNow(new Date()), 1000);
    return () => window.clearInterval(t);
  }, []);
  return <span className="clock">{now.toISOString().slice(0, 19).replace('T', ' ')} UTC</span>;
}

import type { Alert, AlertStatus, Severity } from '../api/types';
import { ago, humanize } from '../lib/format';
import { Seg } from '../components/Seg';

interface Props {
  alerts: Alert[];
  total: number;
  loading: boolean;
  status: AlertStatus | undefined;
  severity: Severity | undefined;
  onStatus: (s: AlertStatus | undefined) => void;
  onSeverity: (s: Severity | undefined) => void;
  selectedId: number | null;
  onSelect: (id: number) => void;
  fresh: ReadonlySet<number>;
}

/** Dense, keyboard-navigable alert list: one row per alert, newest activity first. */
export function AlertQueue(p: Props) {
  const move = (delta: number) => {
    if (!p.alerts.length) return;
    const i = p.alerts.findIndex((a) => a.id === p.selectedId);
    const next = p.alerts[Math.min(p.alerts.length - 1, Math.max(0, (i < 0 ? -1 : i) + delta))];
    p.onSelect(next.id);
    document.getElementById(`alert-${next.id}`)?.focus();
  };

  return (
    <section className="pane" aria-label="Alert queue">
      <div className="pane-head">
        <h2>Alert queue</h2>
        <span className="count">{p.total}</span>
      </div>
      <div className="filters">
        <Seg
          label="Status"
          value={p.status}
          onChange={p.onStatus}
          options={[
            { value: 'OPEN', text: 'OPEN' },
            { value: 'ACKNOWLEDGED', text: 'ACK' },
            { value: 'RESOLVED', text: 'RESOLVED' },
            { value: undefined, text: 'ALL' },
          ]}
        />
        <Seg
          label="Severity"
          value={p.severity}
          onChange={p.onSeverity}
          options={[
            { value: undefined, text: 'ANY' },
            { value: 'HIGH', text: 'HIGH' },
            { value: 'MEDIUM', text: 'MED' },
            { value: 'LOW', text: 'LOW' },
          ]}
        />
      </div>
      <div
        className="pane-body"
        role="listbox"
        aria-label="Alerts"
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown' || e.key === 'j') {
            e.preventDefault();
            move(1);
          } else if (e.key === 'ArrowUp' || e.key === 'k') {
            e.preventDefault();
            move(-1);
          }
        }}
      >
        {p.loading && <div className="empty">LOADING…</div>}
        {!p.loading && p.alerts.length === 0 && <div className="empty">NO ALERTS MATCH</div>}
        {p.alerts.map((a) => (
          <button
            key={a.id}
            id={`alert-${a.id}`}
            type="button"
            role="option"
            aria-selected={a.id === p.selectedId}
            className={`row${p.fresh.has(a.id) ? ' fresh' : ''}`}
            onClick={() => p.onSelect(a.id)}
          >
            <span className={`sev sev-${a.severity}`} aria-label={`${a.severity} severity`} />
            <span className="row-main">
              <span className="row-type">
                {humanize(a.type)}
                {a.status !== 'OPEN' && <span className={`tag ${a.status}`}>{a.status === 'ACKNOWLEDGED' ? 'ACK' : a.status}</span>}
              </span>
              <span className="row-msg" title={a.message}>
                {a.message}
              </span>
              <span className="row-where">{[a.region, a.district].filter(Boolean).join(' · ') || a.domain}</span>
            </span>
            <span className="row-meta">
              <span title={a.lastSeen}>{ago(a.lastSeen)}</span>
              {a.occurrences > 1 && <span title="Occurrences">×{a.occurrences}</span>}
              {p.fresh.has(a.id) && <span className="new-dot" title="Arrived on the live feed" />}
            </span>
          </button>
        ))}
      </div>
    </section>
  );
}

import { useState } from 'react';
import { Link } from 'react-router';
import {
  useAlert,
  useAlertAction,
  useAlertActions,
  useAlertEvidence,
  useCases,
  useOpenCase,
} from '../api/queries';
import type { Alert, Detection } from '../api/types';
import { useSession } from '../auth/AuthContext';
import { atLeast } from '../auth/session';
import { SensorTag, SeverityTag, StatusTag } from '../components/Badges';
import { alertActionsFor, coord, humanize, sensorOf, utc } from '../lib/format';
import { vesselLabel } from '../map/features';

export function AlertDetail({ id, onClose }: { id: number; onClose: () => void }) {
  const alert = useAlert(id);
  const a = alert.data;

  return (
    <aside className="pane" aria-label="Alert detail">
      <div className="pane-head">
        <h2>Alert</h2>
        <span className="mono" style={{ color: 'var(--muted)' }}>
          #{id}
        </span>
        <span style={{ flex: 1 }} />
        <button type="button" className="btn ghost" onClick={onClose} aria-label="Close detail">
          ✕
        </button>
      </div>
      <div className="pane-body">
        {alert.isLoading && <div className="empty">LOADING…</div>}
        {alert.error && <div className="empty error">{alert.error.message}</div>}
        {a && (
          <>
            <Summary a={a} />
            <Decide a={a} />
            <Evidence alertId={a.id} />
            <AuditTrail alertId={a.id} />
          </>
        )}
      </div>
    </aside>
  );
}

function Summary({ a }: { a: Alert }) {
  return (
    <section className="detail-section">
      <div style={{ display: 'flex', gap: 6 }}>
        <SeverityTag severity={a.severity} />
        <StatusTag status={a.status} />
        <span className="tag">{a.domain}</span>
      </div>
      <h3 className="detail-title">{humanize(a.type)}</h3>
      <p style={{ margin: 0, color: 'var(--muted)' }}>{a.message}</p>
      <dl className="kv">
        <dt>Position</dt>
        <dd className="mono">{coord(a.lat, a.lon)}</dd>
        <dt>Region</dt>
        <dd>{[a.region, a.district].filter(Boolean).join(' · ') || '—'}</dd>
        <dt>First seen</dt>
        <dd className="mono">{utc(a.firstSeen)}</dd>
        <dt>Last seen</dt>
        <dd className="mono">{utc(a.lastSeen)}</dd>
        <dt>Occurrences</dt>
        <dd className="mono">{a.occurrences}</dd>
        <dt>Key</dt>
        <dd className="mono" style={{ color: 'var(--dim)' }}>
          {a.alertKey}
        </dd>
      </dl>
    </section>
  );
}

/** Alert actions and case opening. Officers see the outcome but take no decisions here. */
function Decide({ a }: { a: Alert }) {
  const session = useSession();
  const [note, setNote] = useState('');
  const act = useAlertAction(a.id);
  const openCase = useOpenCase();
  const cases = useCases();
  const existing = cases.data?.content.find((c) => c.alertId === a.id);
  const actions = alertActionsFor(a.status, session.role);
  const canOpenCase = atLeast(session.role, 'ANALYST') && !existing && a.status !== 'RESOLVED';
  const busy = act.isPending || openCase.isPending;
  const error = act.error ?? openCase.error;

  return (
    <section className="detail-section">
      <div className="label">Decision</div>
      {existing ? (
        <p style={{ margin: '8px 0 0' }}>
          Case{' '}
          <Link to={`/cases?case=${existing.id}`} className="mono">
            #{existing.id}
          </Link>{' '}
          · <span className="mono">{existing.status}</span>
          {existing.assignee && (
            <>
              {' '}
              · assigned to <span className="mono">{existing.assignee}</span>
            </>
          )}
        </p>
      ) : (
        !atLeast(session.role, 'ANALYST') && (
          <p style={{ margin: '8px 0 0', color: 'var(--dim)' }}>No case yet. Analysts triage alerts.</p>
        )
      )}
      {(actions.length > 0 || canOpenCase) && (
        <>
          <textarea
            className="input"
            style={{ marginTop: 10 }}
            placeholder="Note for the audit trail (optional)"
            value={note}
            maxLength={2000}
            onChange={(e) => setNote(e.target.value)}
          />
          <div className="actions">
            {canOpenCase && (
              <button
                type="button"
                className="btn primary"
                disabled={busy}
                onClick={() =>
                  openCase.mutate(
                    { alertId: a.id, title: humanize(a.type), notes: note || undefined },
                    { onSuccess: () => setNote('') },
                  )
                }
              >
                Open case
              </button>
            )}
            {actions.map((action) => (
              <button
                key={action}
                type="button"
                className={`btn${action === 'RESOLVE' ? ' danger' : ''}`}
                disabled={busy}
                onClick={() => act.mutate({ action, note: note || undefined }, { onSuccess: () => setNote('') })}
              >
                {action === 'ACKNOWLEDGE' ? 'Acknowledge' : action === 'RESOLVE' ? 'Resolve' : 'Reopen'}
              </button>
            ))}
          </div>
        </>
      )}
      {error && <p className="error">{error.message}</p>}
    </section>
  );
}

function Evidence({ alertId }: { alertId: number }) {
  const q = useAlertEvidence(alertId);
  const items = q.data?.content ?? [];
  return (
    <section className="detail-section">
      <div className="label">Evidence · {q.data?.page.totalElements ?? '…'} detections</div>
      {items.map((d) => (
        <EvidenceItem key={d.id} d={d} />
      ))}
    </section>
  );
}

function EvidenceItem({ d }: { d: Detection }) {
  const sensor = sensorOf(d);
  const facts: [string, string | number][] = [];
  facts.push(['who', vesselLabel(d)]);
  if (d.vesselLengthM != null) facts.push(['len', `${Math.round(d.vesselLengthM)} m`]);
  if (d.speedKnots != null) facts.push(['sog', `${d.speedKnots.toFixed(1)} kn`]);
  if (d.loiterMinutes != null) facts.push(['slow', `${d.loiterMinutes} min`]);
  if (d.trackPattern) facts.push(['track', d.trackPattern.toLowerCase()]);
  if (d.shipType != null) facts.push(['type', d.shipType === 30 ? '30 fishing' : d.shipType]);
  if (d.vesselLicensed != null) facts.push(['licence', d.vesselLicensed ? 'yes' : 'none']);
  if (d.partnerMmsi || d.partnerTrackId) {
    facts.push(['with', d.partnerMmsi ? `MMSI ${d.partnerMmsi}` : `track ${d.partnerTrackId}`]);
  }
  if (d.partnerLengthM != null) facts.push(['their len', `${Math.round(d.partnerLengthM)} m`]);
  if (d.smallCraftAlongside) facts.push(['canoes', d.smallCraftAlongside]);
  if (d.zoneCode) facts.push(['zone', d.zoneCode]);
  facts.push(['conf', d.confidence.toFixed(2)]);

  return (
    <div className={`evidence ${sensor}`}>
      <div className="evidence-head">
        <span className="mono">{d.kind}</span>
        <SensorTag sensor={sensor} />
      </div>
      <div className="facts">
        {facts.map(([k, v]) => (
          <span key={k}>
            {k} <b>{v}</b>
          </span>
        ))}
      </div>
      <div className="facts" style={{ color: 'var(--dim)' }}>
        <span>{utc(d.detectedAt)}</span>
        <span>{coord(d.lat, d.lon)}</span>
        {d.vesselSource && <span>{d.vesselSource}</span>}
      </div>
    </div>
  );
}

function AuditTrail({ alertId }: { alertId: number }) {
  const q = useAlertActions(alertId);
  return (
    <section className="detail-section">
      <div className="label">Audit trail</div>
      <ol className="timeline">
        {(q.data ?? []).map((x) => (
          <li key={x.id} className={x.actor === 'system' ? 'system' : 'human'}>
            <div className="when">
              {utc(x.createdAt)} · {x.actor}
            </div>
            <div className="what">
              {x.action}
              {x.fromStatus && x.toStatus && x.fromStatus !== x.toStatus && (
                <span style={{ color: 'var(--dim)' }}>
                  {' '}
                  {x.fromStatus} → {x.toStatus}
                </span>
              )}
            </div>
            {x.note && <div className="note">{x.note}</div>}
          </li>
        ))}
      </ol>
    </section>
  );
}

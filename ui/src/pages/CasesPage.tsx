import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useAssignCase, useCaseHistory, useCases, useChangeCaseStatus } from '../api/queries';
import type { Case, CaseStatus } from '../api/types';
import { useSession } from '../auth/AuthContext';
import { CASE_FLOW, ago, caseMovesFor, coord, humanize, utc } from '../lib/format';
import { useDomain } from '../components/useDomain';

const OFFICERS = ['ama', 'kwame', 'esi']; // demo roster; any username works

export function CasesPage() {
  const [domain] = useDomain();
  const session = useSession();
  const [params, setParams] = useSearchParams();
  const [mineOnly, setMineOnly] = useState(session.role === 'OFFICER');
  const cases = useCases(domain);
  const selectedId = params.get('case') ? Number(params.get('case')) : null;
  const all = (cases.data?.content ?? []).filter((c) => !mineOnly || c.assignee === session.username);
  const selected = all.find((c) => c.id === selectedId) ?? cases.data?.content.find((c) => c.id === selectedId);

  const select = (id: number | null) =>
    setParams((p) => {
      if (id == null) p.delete('case');
      else p.set('case', String(id));
      return p;
    });

  return (
    <div className={`board${selected ? ' with-detail' : ''}`}>
      {CASE_FLOW.map((status) => {
        const inColumn = all.filter((c) => c.status === status);
        return (
          <section key={status} className="column" aria-label={`${status} cases`}>
            <div className={`column-head ${status}`}>
              <span className="label" style={{ color: 'var(--text)' }}>
                {status}
              </span>
              <span className="mono" style={{ color: 'var(--muted)' }}>
                {inColumn.length}
              </span>
            </div>
            <div className="column-body">
              {status === 'REPORTED' && (
                <label className="label" style={{ display: 'flex', gap: 6, alignItems: 'center', cursor: 'pointer' }}>
                  <input type="checkbox" checked={mineOnly} onChange={(e) => setMineOnly(e.target.checked)} />
                  Assigned to me only
                </label>
              )}
              {inColumn.map((c) => (
                <CaseCard key={c.id} c={c} selected={c.id === selectedId} mine={c.assignee === session.username} onClick={() => select(c.id)} />
              ))}
              {cases.isLoading && <div className="empty">LOADING…</div>}
            </div>
          </section>
        );
      })}
      {selected && <CaseDetail key={selected.id} c={selected} onClose={() => select(null)} />}
    </div>
  );
}

function CaseCard({ c, selected, mine, onClick }: { c: Case; selected: boolean; mine: boolean; onClick: () => void }) {
  return (
    <button type="button" className="card" aria-selected={selected} onClick={onClick}>
      <div className="card-top">
        <span>CASE-{String(c.id).padStart(4, '0')}</span>
        <span className="tag">{c.domain}</span>
      </div>
      <div className="card-title">{c.title}</div>
      <div className="card-foot">
        <span className={mine ? 'mine' : undefined}>{c.assignee ?? 'unassigned'}</span>
        <span title={c.updatedAt}>{ago(c.updatedAt)}</span>
      </div>
    </button>
  );
}

function CaseDetail({ c, onClose }: { c: Case; onClose: () => void }) {
  const session = useSession();
  const history = useCaseHistory(c.id);
  const change = useChangeCaseStatus(c.id);
  const assign = useAssignCase(c.id);
  const [note, setNote] = useState('');
  const [assignee, setAssignee] = useState(c.assignee ?? '');
  const moves = caseMovesFor(c.status, session.role, session.username, c.assignee);
  const error = change.error ?? assign.error;
  const busy = change.isPending || assign.isPending;

  return (
    <aside className="pane" aria-label="Case detail" style={{ borderLeft: '1px solid var(--line)' }}>
      <div className="pane-head">
        <h2>CASE-{String(c.id).padStart(4, '0')}</h2>
        <span style={{ flex: 1 }} />
        <button type="button" className="btn ghost" onClick={onClose} aria-label="Close detail">
          ✕
        </button>
      </div>
      <div className="pane-body">
        <section className="detail-section">
          <div style={{ display: 'flex', gap: 6 }}>
            <span className="tag">{c.status}</span>
            <span className="tag">{c.domain}</span>
          </div>
          <h3 className="detail-title">{c.title}</h3>
          {c.notes && <p style={{ margin: 0, color: 'var(--muted)' }}>{c.notes}</p>}
          <dl className="kv">
            <dt>Alert</dt>
            <dd className="mono">
              {c.alertId ? <Link to={`/?alert=${c.alertId}`}>#{c.alertId}</Link> : '—'}
            </dd>
            <dt>Position</dt>
            <dd className="mono">{coord(c.lat, c.lon)}</dd>
            <dt>Region</dt>
            <dd>{[c.region, c.district].filter(Boolean).join(' · ') || '—'}</dd>
            <dt>Assignee</dt>
            <dd className="mono">{c.assignee ?? 'unassigned'}</dd>
            <dt>Opened</dt>
            <dd className="mono">
              {utc(c.createdAt)} · {c.createdBy}
            </dd>
          </dl>
        </section>

        <section className="detail-section">
          <div className="label">Next step</div>
          {moves.length === 0 ? (
            <p style={{ margin: '8px 0 0', color: 'var(--dim)' }}>
              {c.status === 'CLOSED' || c.status === 'DISMISSED'
                ? 'This case is finished.'
                : 'Only the assigned officer, an analyst or an admin can move this case.'}
            </p>
          ) : (
            <>
              <textarea
                className="input"
                style={{ marginTop: 10 }}
                placeholder="What was found or done (recorded in the history)"
                value={note}
                maxLength={2000}
                onChange={(e) => setNote(e.target.value)}
              />
              <div className="actions">
                {moves.map((s: CaseStatus) => (
                  <button
                    key={s}
                    type="button"
                    className={`btn${s === 'DISMISSED' ? ' danger' : ' primary'}`}
                    disabled={busy}
                    onClick={() => change.mutate({ status: s, note: note || undefined }, { onSuccess: () => setNote('') })}
                  >
                    {s === 'DISMISSED' ? 'Dismiss' : `Mark ${s.toLowerCase()}`}
                  </button>
                ))}
              </div>
            </>
          )}
          {session.role === 'ADMIN' && c.status !== 'CLOSED' && c.status !== 'DISMISSED' && (
            <form
              className="actions"
              style={{ alignItems: 'center' }}
              onSubmit={(e) => {
                e.preventDefault();
                if (assignee.trim()) assign.mutate({ assignee: assignee.trim() });
              }}
            >
              <input
                className="input mono"
                style={{ flex: 1 }}
                list="officers"
                aria-label="Assignee"
                placeholder="officer username"
                value={assignee}
                onChange={(e) => setAssignee(e.target.value)}
              />
              <datalist id="officers">
                {OFFICERS.map((o) => (
                  <option key={o} value={o} />
                ))}
              </datalist>
              <button type="submit" className="btn" disabled={busy || !assignee.trim() || assignee.trim() === c.assignee}>
                Assign
              </button>
            </form>
          )}
          {error && <p className="error">{error.message}</p>}
        </section>

        <section className="detail-section">
          <div className="label">History</div>
          <ol className="timeline">
            {(history.data ?? []).map((h) => (
              <li key={h.id} className="human">
                <div className="when">
                  {utc(h.createdAt)} · {h.actor}
                </div>
                <div className="what">
                  {humanize(h.eventType)}
                  {h.toStatus && <span style={{ color: 'var(--dim)' }}> {h.fromStatus ? `${h.fromStatus} → ` : ''}{h.toStatus}</span>}
                  {h.assignee && <span style={{ color: 'var(--dim)' }}> → {h.assignee}</span>}
                </div>
                {h.note && <div className="note">{h.note}</div>}
              </li>
            ))}
          </ol>
        </section>
      </div>
    </aside>
  );
}

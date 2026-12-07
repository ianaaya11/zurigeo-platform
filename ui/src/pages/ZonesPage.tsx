import { useZones } from '../api/queries';
import { useDomain } from '../components/useDomain';
import { humanize } from '../lib/format';

/** The register that screening reads: licences, maritime zones and closed seasons. */
export function ZonesPage() {
  const [domain] = useDomain();
  const zones = useZones();
  const list = (zones.data?.content ?? []).filter((z) => !domain || z.domain === domain);
  const today = new Date().toISOString().slice(0, 10);

  return (
    <div className="table-wrap">
      <table className="grid">
        <thead>
          <tr>
            {['Code', 'Name', 'Type', 'Holder / category', 'Status', 'Valid'].map((h) => (
              <th key={h} className="label">
                {h}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {list.map((z) => {
            const inForce = z.status === 'ACTIVE' && z.validFrom <= today && (!z.validTo || z.validTo >= today);
            return (
              <tr key={z.id}>
                <td className="mono">{z.code}</td>
                <td>{z.name}</td>
                <td className="mono">{humanize(z.type)}</td>
                <td>{z.holder ?? z.category ?? '—'}</td>
                <td>
                  <span className="tag" style={inForce ? { color: 'var(--signal)', borderColor: 'rgba(61,220,151,.4)' } : undefined}>
                    {inForce ? 'IN FORCE' : z.status}
                  </span>
                </td>
                <td className="mono" style={{ color: 'var(--muted)' }}>
                  {z.validFrom} → {z.validTo ?? 'open'}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      {zones.isLoading && <div className="empty">LOADING…</div>}
    </div>
  );
}

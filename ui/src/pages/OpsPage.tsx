import { lazy, Suspense, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router';
import { useAlerts, useRecentDetections, useZones } from '../api/queries';
import type { AlertStatus, Severity } from '../api/types';
import { useLive } from '../api/live';
import { useDomain } from '../components/useDomain';
import { AlertDetail } from './AlertDetail';
import { AlertQueue } from './AlertQueue';

// MapLibre is most of the bundle: load it in its own chunk, after the shell and queue render.
const OpsMap = lazy(() => import('../map/OpsMap').then((m) => ({ default: m.OpsMap })));

export function OpsPage() {
  const [domain] = useDomain();
  const [params, setParams] = useSearchParams();
  const [status, setStatus] = useState<AlertStatus | undefined>('OPEN');
  const [severity, setSeverity] = useState<Severity | undefined>();
  const selectedId = params.get('alert') ? Number(params.get('alert')) : null;
  const { fresh } = useLive();

  const alerts = useAlerts({ domain, status, severity });
  const detections = useRecentDetections(domain);
  const zones = useZones();

  const list = alerts.data?.content ?? [];
  const zoneList = useMemo(
    () => (zones.data?.content ?? []).filter((z) => !domain || z.domain === domain),
    [zones.data, domain],
  );

  const select = (id: number | null) =>
    setParams((p) => {
      if (id == null) p.delete('alert');
      else p.set('alert', String(id));
      return p;
    });

  return (
    <div className={`ops${selectedId != null ? ' with-detail' : ''}`}>
      <AlertQueue
        alerts={list}
        total={alerts.data?.page.totalElements ?? 0}
        loading={alerts.isLoading}
        status={status}
        severity={severity}
        onStatus={setStatus}
        onSeverity={setSeverity}
        selectedId={selectedId}
        onSelect={select}
        fresh={fresh}
      />
      <Suspense fallback={<div className="map-wrap" />}>
        <OpsMap
          alerts={list}
          detections={detections.data?.content ?? []}
          zones={zoneList}
          selectedId={selectedId}
          onSelect={select}
        />
      </Suspense>
      {selectedId != null && <AlertDetail key={selectedId} id={selectedId} onClose={() => select(null)} />}
    </div>
  );
}

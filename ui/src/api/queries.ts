import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, qs } from './client';
import type {
  Alert,
  AlertAction,
  AlertActionType,
  AlertStatus,
  Case,
  CaseHistory,
  CaseStatus,
  Detection,
  Domain,
  Page,
  Severity,
  Zone,
} from './types';

export interface AlertFilter {
  domain?: Domain;
  status?: AlertStatus;
  severity?: Severity;
}

// One key prefix per resource, so a live event can invalidate everything about it at once.
export const keys = {
  alerts: ['alerts'] as const,
  cases: ['cases'] as const,
  detections: ['detections'] as const,
  zones: ['zones'] as const,
};

export function useAlerts(f: AlertFilter) {
  return useQuery({
    queryKey: [...keys.alerts, 'list', f],
    queryFn: () => api<Page<Alert>>(`/api/alerts${qs({ ...f, size: 200 })}`),
  });
}

export function useAlert(id: number | null) {
  return useQuery({
    queryKey: [...keys.alerts, 'one', id],
    queryFn: () => api<Alert>(`/api/alerts/${id}`),
    enabled: id != null,
  });
}

export function useAlertActions(id: number | null) {
  return useQuery({
    queryKey: [...keys.alerts, 'actions', id],
    queryFn: () => api<AlertAction[]>(`/api/alerts/${id}/actions`),
    enabled: id != null,
  });
}

export function useAlertEvidence(id: number | null) {
  return useQuery({
    queryKey: [...keys.detections, 'alert', id],
    queryFn: () => api<Page<Detection>>(`/api/detections${qs({ alertId: id, size: 100 })}`),
    enabled: id != null,
  });
}

/** Recent detections of every outcome: the map shows what was screened out, not only what alerted. */
export function useRecentDetections(domain?: Domain) {
  return useQuery({
    queryKey: [...keys.detections, 'recent', domain],
    queryFn: () => api<Page<Detection>>(`/api/detections${qs({ domain, size: 500 })}`),
  });
}

export function useZones() {
  return useQuery({
    queryKey: [...keys.zones],
    queryFn: () => api<Page<Zone>>(`/api/zones${qs({ size: 500 })}`),
    staleTime: 5 * 60_000,
  });
}

export function useCases(domain?: Domain) {
  return useQuery({
    queryKey: [...keys.cases, 'list', domain],
    queryFn: () => api<Page<Case>>(`/api/cases${qs({ domain, size: 500 })}`),
  });
}

export function useCaseHistory(id: number | null) {
  return useQuery({
    queryKey: [...keys.cases, 'history', id],
    queryFn: () => api<CaseHistory[]>(`/api/cases/${id}/history`),
    enabled: id != null,
  });
}

function useInvalidating<V, R>(fn: (v: V) => Promise<R>) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSuccess: () => {
      // Case work also moves alerts (opening acknowledges, closing resolves): refresh both.
      void qc.invalidateQueries({ queryKey: keys.alerts });
      void qc.invalidateQueries({ queryKey: keys.cases });
    },
  });
}

export function useAlertAction(id: number) {
  return useInvalidating((v: { action: AlertActionType; note?: string }) =>
    api<Alert>(`/api/alerts/${id}/actions`, { method: 'POST', json: v }),
  );
}

export function useOpenCase() {
  return useInvalidating((v: { alertId: number; title?: string; notes?: string }) =>
    api<Case>('/api/cases', { method: 'POST', json: v }),
  );
}

export function useChangeCaseStatus(id: number) {
  return useInvalidating((v: { status: CaseStatus; note?: string }) =>
    api<Case>(`/api/cases/${id}/status`, { method: 'POST', json: v }),
  );
}

export function useAssignCase(id: number) {
  return useInvalidating((v: { assignee: string; note?: string }) =>
    api<Case>(`/api/cases/${id}/assign`, { method: 'POST', json: v }),
  );
}

import type { AlertStatus, CaseStatus, Detection, Role, Severity } from '../api/types';

/** How a detection was observed. Drives the evidence badge and the map marker colour. */
export type Sensor = 'SATELLITE' | 'AIS' | 'RADAR' | 'AIS+RADAR';

export function sensorOf(d: Pick<Detection, 'domain' | 'vesselSource' | 'kind'>): Sensor {
  const src = (d.vesselSource ?? '').toUpperCase();
  if (src.includes('AIS') && src.includes('RADAR')) return 'AIS+RADAR';
  if (src.includes('COASTAL_RADAR') || d.kind.startsWith('RADAR_') || d.kind.startsWith('COASTAL_RADAR')) return 'RADAR';
  if (src === 'AIS' || d.kind.startsWith('AIS_')) return 'AIS';
  return 'SATELLITE'; // mining sweeps and SAR / optical vessel detections
}

/** UPPER_SNAKE to a readable label: DARK_VESSEL_IEZ -> "Dark vessel IEZ". */
export function humanize(code: string): string {
  const acronyms = new Set(['IEZ', 'EEZ', 'MPA', 'AIS', 'SAR', 'GFW', 'MMSI']);
  return code
    .split('_')
    .map((w, i) => (acronyms.has(w) ? w : i === 0 ? w.charAt(0) + w.slice(1).toLowerCase() : w.toLowerCase()))
    .join(' ');
}

const MIN = 60_000;
const HOUR = 60 * MIN;
const DAY = 24 * HOUR;

export function ago(iso: string, now = Date.now()): string {
  const ms = Math.max(0, now - Date.parse(iso));
  if (ms < MIN) return 'now';
  if (ms < HOUR) return `${Math.floor(ms / MIN)}m`;
  if (ms < DAY) return `${Math.floor(ms / HOUR)}h`;
  return `${Math.floor(ms / DAY)}d`;
}

/** 6.5010 N, 2.5010 W: hemisphere letters, fixed precision, for a mono column. */
export function coord(lat: number | null | undefined, lon: number | null | undefined): string {
  if (lat == null || lon == null) return '—';
  const ns = lat >= 0 ? 'N' : 'S';
  const ew = lon >= 0 ? 'E' : 'W';
  return `${Math.abs(lat).toFixed(4)}°${ns} ${Math.abs(lon).toFixed(4)}°${ew}`;
}

export function utc(iso: string): string {
  return iso.replace('T', ' ').replace(/\.\d+/, '').replace('Z', 'Z');
}

export const SEVERITY_RANK: Record<Severity, number> = { HIGH: 0, MEDIUM: 1, LOW: 2 };

/** Alert actions a person may take, mirroring AlertActionType.allowedFrom and the security rules. */
export function alertActionsFor(status: AlertStatus, role: Role): ('ACKNOWLEDGE' | 'RESOLVE' | 'REOPEN')[] {
  if (role === 'OFFICER') return [];
  switch (status) {
    case 'OPEN':
      return ['ACKNOWLEDGE', 'RESOLVE'];
    case 'ACKNOWLEDGED':
      return ['RESOLVE', 'REOPEN'];
    case 'RESOLVED':
      return ['REOPEN'];
  }
}

export const CASE_FLOW: CaseStatus[] = ['REPORTED', 'VERIFIED', 'ACTIONED', 'CLOSED', 'DISMISSED'];

const NEXT: Record<CaseStatus, CaseStatus[]> = {
  REPORTED: ['VERIFIED', 'DISMISSED'],
  VERIFIED: ['ACTIONED', 'DISMISSED'],
  ACTIONED: ['CLOSED'],
  CLOSED: [],
  DISMISSED: [],
};

/**
 * Case moves a person may make, mirroring CaseStatus.allowedNext and CaseService: officers only on
 * cases assigned to them. The server enforces both; this only decides which buttons to show.
 */
export function caseMovesFor(
  status: CaseStatus,
  role: Role,
  username: string,
  assignee: string | null,
): CaseStatus[] {
  if (role === 'OFFICER' && assignee !== username) return [];
  return NEXT[status];
}

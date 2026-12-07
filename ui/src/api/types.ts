// Mirrors the enforcement-service DTOs (AlertDtos, CaseDtos, DetectionDtos, ZoneDtos).

export type Domain = 'MINING' | 'FISHING';
export type Role = 'OFFICER' | 'ANALYST' | 'ADMIN';
export type Severity = 'LOW' | 'MEDIUM' | 'HIGH';
export type AlertStatus = 'OPEN' | 'ACKNOWLEDGED' | 'RESOLVED';
export type AlertActionType = 'RAISED' | 'ESCALATED' | 'ACKNOWLEDGE' | 'RESOLVE' | 'REOPEN';
export type CaseStatus = 'REPORTED' | 'VERIFIED' | 'ACTIONED' | 'CLOSED' | 'DISMISSED';
export type Outcome = 'LOW_CONFIDENCE' | 'LICENSED' | 'NOT_FLAGGED' | 'OUTSIDE_JURISDICTION' | 'FLAGGED';
export type ZoneType =
  | 'MINING_LICENCE'
  | 'EEZ'
  | 'INSHORE_EXCLUSIVE_ZONE'
  | 'MARINE_PROTECTED_AREA'
  | 'CLOSED_SEASON'
  | 'PORT_AREA';
export type ZoneStatus = 'ACTIVE' | 'SUSPENDED' | 'REVOKED' | 'EXPIRED';

export interface Page<T> {
  content: T[];
  page: { size: number; number: number; totalElements: number; totalPages: number };
}

export interface Alert {
  id: number;
  alertKey: string;
  domain: Domain;
  type: string;
  severity: Severity;
  status: AlertStatus;
  region: string | null;
  district: string | null;
  lat: number | null;
  lon: number | null;
  zoneId: number | null;
  message: string;
  occurrences: number;
  firstSeen: string;
  lastSeen: string;
}

export interface AlertAction {
  id: number;
  action: AlertActionType;
  fromStatus: AlertStatus | null;
  toStatus: AlertStatus | null;
  note: string | null;
  actor: string;
  createdAt: string;
}

export interface Detection {
  id: number;
  detectionId: string;
  sweepId: string | null;
  domain: Domain;
  detectedAt: string;
  imageryStart: string | null;
  imageryEnd: string | null;
  lat: number;
  lon: number;
  areaKm2: number;
  region: string | null;
  district: string | null;
  kind: string;
  confidence: number;
  mmsi: string | null;
  aisMatched: boolean | null;
  vesselLengthM: number | null;
  vesselLicensed: boolean | null;
  vesselSource: string | null;
  shipType: number | null;
  speedKnots: number | null;
  loiterMinutes: number | null;
  trackPattern: string | null;
  partnerMmsi: string | null;
  partnerShipType: number | null;
  smallCraftAlongside: number | null;
  trackId: string | null;
  partnerTrackId: string | null;
  partnerLengthM: number | null;
  outcome: Outcome;
  zoneCode: string | null;
  alertId: number | null;
}

export interface Case {
  id: number;
  alertId: number | null;
  domain: Domain;
  title: string;
  region: string | null;
  district: string | null;
  lat: number | null;
  lon: number | null;
  status: CaseStatus;
  assignee: string | null;
  notes: string | null;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface CaseHistory {
  id: number;
  eventType: string;
  fromStatus: CaseStatus | null;
  toStatus: CaseStatus | null;
  assignee: string | null;
  note: string | null;
  actor: string;
  createdAt: string;
}

export interface Zone {
  id: number;
  code: string;
  name: string;
  domain: Domain;
  type: ZoneType;
  holder: string | null;
  category: string | null;
  status: ZoneStatus;
  validFrom: string;
  validTo: string | null;
  geometry: GeoJSON.Geometry;
}

/** RFC 7807 body returned by ApiExceptionHandler. */
export interface Problem {
  title?: string;
  detail?: string;
  status?: number;
}

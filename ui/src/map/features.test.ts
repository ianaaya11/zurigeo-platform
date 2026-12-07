import { describe, expect, it } from 'vitest';
import type { Alert, Detection } from '../api/types';
import { alertFeatures, detectionFeatures, vesselLabel } from './features';

const det = (over: Partial<Detection>): Detection =>
  ({
    id: 1, detectionId: 'd1', sweepId: null, domain: 'FISHING', detectedAt: '2026-12-07T10:00:00Z',
    imageryStart: null, imageryEnd: null, lat: 5, lon: -1, areaKm2: 0, region: null, district: null,
    kind: 'SAR_VESSEL', confidence: 0.9, mmsi: null, aisMatched: null, vesselLengthM: null,
    vesselLicensed: null, vesselSource: null, shipType: null, speedKnots: null, loiterMinutes: null,
    trackPattern: null, partnerMmsi: null, partnerShipType: null, smallCraftAlongside: null,
    trackId: null, partnerTrackId: null, partnerLengthM: null, outcome: 'FLAGGED', zoneCode: null, alertId: null,
    ...over,
  }) as Detection;

describe('map features', () => {
  it('drops alerts without a position', () => {
    const a = { id: 1, lat: null, lon: null } as Alert;
    const b = { id: 2, lat: 5, lon: -1, severity: 'HIGH', status: 'OPEN' } as Alert;
    expect(alertFeatures([a, b]).features.map((f) => f.properties?.id)).toEqual([2]);
  });

  it('puts GeoJSON coordinates in lon, lat order', () => {
    const f = detectionFeatures([det({ lat: 4.5, lon: -2.25 })]).features[0];
    expect(f.geometry).toEqual({ type: 'Point', coordinates: [-2.25, 4.5] });
  });

  it('marks screened-out detections so the map can fade them', () => {
    const fs = detectionFeatures([det({ outcome: 'LICENSED' }), det({ outcome: 'FLAGGED' })]).features;
    expect(fs.map((f) => f.properties?.flagged)).toEqual([false, true]);
  });

  it('names the vessel by MMSI, then radar track, then AIS status', () => {
    expect(vesselLabel(det({ mmsi: '627000004' }))).toBe('MMSI 627000004');
    expect(vesselLabel(det({ trackId: 'GH-TEMA/T-7' }))).toBe('track GH-TEMA/T-7');
    expect(vesselLabel(det({ aisMatched: false }))).toBe('no AIS match');
    expect(vesselLabel(det({ domain: 'MINING', areaKm2: 0.2 }))).toBe('0.200 km²');
  });
});

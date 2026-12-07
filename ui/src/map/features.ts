import type { Alert, Detection, Zone } from '../api/types';
import { sensorOf } from '../lib/format';

type FC = GeoJSON.FeatureCollection;

const SENSOR_TEXT = { SATELLITE: 'Satellite', AIS: 'AIS', RADAR: 'Coastal radar', 'AIS+RADAR': 'AIS + radar' };

export function alertFeatures(alerts: Alert[]): FC {
  return {
    type: 'FeatureCollection',
    features: alerts
      .filter((a) => a.lat != null && a.lon != null)
      .map((a) => ({
        type: 'Feature',
        geometry: { type: 'Point', coordinates: [a.lon!, a.lat!] },
        properties: { id: a.id, severity: a.severity, status: a.status },
      })),
  };
}

/** Who the detection is about: an MMSI, a radar track, or (satellite, mining) nothing. */
export function vesselLabel(d: Detection): string {
  if (d.mmsi) return `MMSI ${d.mmsi}`;
  if (d.trackId) return `track ${d.trackId}`;
  if (d.domain === 'FISHING') return d.aisMatched === false ? 'no AIS match' : 'unidentified';
  return `${d.areaKm2.toFixed(3)} km²`;
}

export function detectionFeatures(detections: Detection[]): FC {
  return {
    type: 'FeatureCollection',
    features: detections.map((d) => {
      const sensor = sensorOf(d);
      return {
        type: 'Feature',
        geometry: { type: 'Point', coordinates: [d.lon, d.lat] },
        properties: {
          id: d.id,
          sensor,
          sensorText: SENSOR_TEXT[sensor],
          flagged: d.outcome === 'FLAGGED',
          outcome: d.outcome,
          kind: d.kind,
          who: vesselLabel(d),
          when: d.detectedAt.replace('T', ' ').slice(0, 16) + 'Z',
        },
      };
    }),
  };
}

export function zoneFeatures(zones: Zone[]): FC {
  return {
    type: 'FeatureCollection',
    features: zones
      .filter((z) => z.geometry)
      .map((z) => ({
        type: 'Feature',
        geometry: z.geometry,
        properties: { id: z.id, code: z.code, type: z.type, status: z.status },
      })),
  };
}

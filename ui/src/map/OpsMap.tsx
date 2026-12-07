import { useEffect, useRef, useState } from 'react';
import maplibregl, { type GeoJSONSource, type Map as MlMap } from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import type { Alert, Detection, Zone } from '../api/types';
import { coord } from '../lib/format';
import { alertFeatures, detectionFeatures, zoneFeatures } from './features';

// Dark vector basemap, no API key. Swap for a self-hosted style in a locked-down deployment.
const STYLE = 'https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json';

const SEVERITY_COLOR = ['match', ['get', 'severity'], 'HIGH', '#ff5c5c', 'MEDIUM', '#ffb03a', '#8c98a8'];
const SENSOR_COLOR = ['match', ['get', 'sensor'], 'AIS', '#38bdf8', 'SATELLITE', '#a78bfa', '#f472b6'];
const ZONE_COLOR = [
  'match',
  ['get', 'type'],
  'MINING_LICENCE', '#3ddc97',
  'MARINE_PROTECTED_AREA', '#2dd4bf',
  'INSHORE_EXCLUSIVE_ZONE', '#38bdf8',
  'CLOSED_SEASON', '#ffb03a',
  '#56626f',
];

interface Props {
  alerts: Alert[];
  detections: Detection[];
  zones: Zone[];
  selectedId: number | null;
  onSelect: (id: number) => void;
}

/**
 * Alerts (solid, by severity, a halo while OPEN) over the detections behind them (rings, by sensor:
 * satellite, AIS, coastal radar) over the zones that decide jurisdiction and licensing.
 */
export function OpsMap({ alerts, detections, zones, selectedId, onSelect }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const mapRef = useRef<MlMap | null>(null);
  const [ready, setReady] = useState(false);
  const [cursor, setCursor] = useState<{ lat: number; lon: number } | null>(null);
  const onSelectRef = useRef(onSelect);
  onSelectRef.current = onSelect;

  useEffect(() => {
    if (!container.current) return;
    const map = new maplibregl.Map({
      container: container.current,
      style: STYLE,
      center: [-1.4, 5.6], // Ghana: mining belt inland, EEZ offshore
      zoom: 5.6,
      attributionControl: { compact: true },
    });
    mapRef.current = map;
    map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
    map.addControl(new maplibregl.ScaleControl({ unit: 'metric' }), 'bottom-right');

    map.on('load', () => {
      const empty = { type: 'FeatureCollection' as const, features: [] };
      map.addSource('zones', { type: 'geojson', data: empty });
      map.addSource('detections', { type: 'geojson', data: empty });
      map.addSource('alerts', { type: 'geojson', data: empty });

      map.addLayer({
        id: 'zones-fill',
        type: 'fill',
        source: 'zones',
        paint: { 'fill-color': ZONE_COLOR as never, 'fill-opacity': ['case', ['==', ['get', 'type'], 'EEZ'], 0.02, 0.08] },
      });
      map.addLayer({
        id: 'zones-line',
        type: 'line',
        source: 'zones',
        paint: { 'line-color': ZONE_COLOR as never, 'line-width': 1, 'line-dasharray': [3, 2], 'line-opacity': 0.7 },
      });
      map.addLayer({
        id: 'detections',
        type: 'circle',
        source: 'detections',
        paint: {
          'circle-radius': ['interpolate', ['linear'], ['zoom'], 5, 3, 10, 6],
          'circle-color': 'rgba(0,0,0,0)',
          'circle-stroke-color': SENSOR_COLOR as never,
          'circle-stroke-width': 1.5,
          'circle-stroke-opacity': ['case', ['get', 'flagged'], 1, 0.35],
        },
      });
      map.addLayer({
        id: 'alerts-halo',
        type: 'circle',
        source: 'alerts',
        filter: ['==', ['get', 'status'], 'OPEN'],
        paint: { 'circle-radius': 15, 'circle-color': SEVERITY_COLOR as never, 'circle-opacity': 0.16, 'circle-blur': 0.4 },
      });
      map.addLayer({
        id: 'alerts',
        type: 'circle',
        source: 'alerts',
        paint: {
          'circle-radius': 6,
          'circle-color': SEVERITY_COLOR as never,
          'circle-opacity': ['case', ['==', ['get', 'status'], 'RESOLVED'], 0.35, 1],
          'circle-stroke-color': '#07090c',
          'circle-stroke-width': 1.5,
        },
      });
      map.addLayer({
        id: 'alerts-selected',
        type: 'circle',
        source: 'alerts',
        filter: ['==', ['get', 'id'], -1],
        paint: { 'circle-radius': 12, 'circle-color': 'rgba(0,0,0,0)', 'circle-stroke-color': '#3ddc97', 'circle-stroke-width': 2 },
      });

      map.on('click', 'alerts', (e) => {
        const id = e.features?.[0]?.properties?.id;
        if (typeof id === 'number') onSelectRef.current(id);
      });
      map.on('click', 'detections', (e) => {
        const f = e.features?.[0];
        if (!f || map.queryRenderedFeatures(e.point, { layers: ['alerts'] }).length) return;
        new maplibregl.Popup({ closeButton: false, maxWidth: '280px' })
          .setLngLat(e.lngLat)
          .setHTML(popupHtml(f.properties as Record<string, unknown>))
          .addTo(map);
      });
      for (const layer of ['alerts', 'detections']) {
        map.on('mouseenter', layer, () => (map.getCanvas().style.cursor = 'pointer'));
        map.on('mouseleave', layer, () => (map.getCanvas().style.cursor = ''));
      }
      setReady(true);
    });
    map.on('mousemove', (e) => setCursor({ lat: e.lngLat.lat, lon: e.lngLat.lng }));

    return () => {
      map.remove();
      mapRef.current = null;
      setReady(false);
    };
  }, []);

  useEffect(() => {
    if (ready) (mapRef.current?.getSource('zones') as GeoJSONSource).setData(zoneFeatures(zones));
  }, [ready, zones]);

  useEffect(() => {
    if (ready) (mapRef.current?.getSource('detections') as GeoJSONSource).setData(detectionFeatures(detections));
  }, [ready, detections]);

  useEffect(() => {
    if (ready) (mapRef.current?.getSource('alerts') as GeoJSONSource).setData(alertFeatures(alerts));
  }, [ready, alerts]);

  useEffect(() => {
    const map = mapRef.current;
    if (!ready || !map) return;
    map.setFilter('alerts-selected', ['==', ['get', 'id'], selectedId ?? -1]);
    const a = alerts.find((x) => x.id === selectedId);
    if (a?.lat != null && a.lon != null) {
      map.easeTo({ center: [a.lon, a.lat], zoom: Math.max(map.getZoom(), 8), duration: 600 });
    }
    // Only when the selection changes, not on every list refresh.
  }, [ready, selectedId]);

  return (
    <div className="map-wrap">
      <div ref={container} className="map" />
      <Legend />
      {cursor && <div className="coords">{coord(cursor.lat, cursor.lon)}</div>}
    </div>
  );
}

function Legend() {
  return (
    <div className="legend" aria-label="Map legend">
      <span className="label">Alerts</span>
      <span className="legend-item"><i className="swatch" style={{ background: '#ff5c5c' }} /> High</span>
      <span className="legend-item"><i className="swatch" style={{ background: '#ffb03a' }} /> Medium</span>
      <span className="legend-item"><i className="swatch" style={{ background: '#8c98a8' }} /> Low</span>
      <span className="label" style={{ marginTop: 4 }}>Detections</span>
      <span className="legend-item"><i className="swatch ring" style={{ borderColor: '#a78bfa' }} /> Satellite</span>
      <span className="legend-item"><i className="swatch ring" style={{ borderColor: '#38bdf8' }} /> AIS</span>
      <span className="legend-item"><i className="swatch ring" style={{ borderColor: '#f472b6' }} /> Coastal radar</span>
      <span className="label" style={{ marginTop: 4 }}>Zones</span>
      <span className="legend-item"><i className="swatch zone" style={{ borderColor: '#3ddc97' }} /> Mining licence</span>
      <span className="legend-item"><i className="swatch zone" style={{ borderColor: '#38bdf8' }} /> Inshore exclusive</span>
      <span className="legend-item"><i className="swatch zone" style={{ borderColor: '#2dd4bf' }} /> Protected area</span>
    </div>
  );
}

function esc(v: unknown): string {
  return String(v ?? '').replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
}

function popupHtml(p: Record<string, unknown>): string {
  return `<div class="label">${esc(p.sensorText)} · ${esc(p.outcome)}</div>
    <div class="mono" style="margin-top:4px">${esc(p.kind)}</div>
    <div class="mono" style="color:#8592a1">${esc(p.who)}</div>
    <div class="mono" style="color:#56626f">${esc(p.when)}</div>`;
}

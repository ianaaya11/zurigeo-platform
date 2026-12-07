import type { AlertStatus, Severity } from '../api/types';
import type { Sensor } from '../lib/format';

export const SeverityTag = ({ severity }: { severity: Severity }) => (
  <span className={`tag ${severity}`}>{severity}</span>
);

export const StatusTag = ({ status }: { status: AlertStatus }) => <span className={`tag ${status}`}>{status}</span>;

const SENSOR_TEXT: Record<Sensor, string> = {
  SATELLITE: 'Satellite',
  AIS: 'AIS',
  RADAR: 'Coastal radar',
  'AIS+RADAR': 'AIS + radar',
};

export const SensorTag = ({ sensor }: { sensor: Sensor }) => (
  <span className={`tag sensor ${sensor}`}>{SENSOR_TEXT[sensor]}</span>
);

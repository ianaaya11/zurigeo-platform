import { describe, expect, it } from 'vitest';
import { ago, alertActionsFor, caseMovesFor, coord, humanize, sensorOf } from './format';

describe('sensorOf', () => {
  const d = (kind: string, vesselSource: string | null, domain: 'MINING' | 'FISHING' = 'FISHING') => ({ kind, vesselSource, domain });

  it('classifies each source the pipeline produces', () => {
    expect(sensorOf(d('BARE_SOIL', null, 'MINING'))).toBe('SATELLITE');
    expect(sensorOf(d('SAR_VESSEL', 'CLIENT_SAR'))).toBe('SATELLITE');
    expect(sensorOf(d('SMALL_CRAFT_ALONGSIDE', 'GFW_SAR'))).toBe('SATELLITE');
    expect(sensorOf(d('AIS_LOITERING', 'AIS'))).toBe('AIS');
    expect(sensorOf(d('AIS_ENCOUNTER', 'AIS'))).toBe('AIS');
    expect(sensorOf(d('COASTAL_RADAR_TARGET', 'COASTAL_RADAR'))).toBe('RADAR');
    expect(sensorOf(d('RADAR_LOITERING', 'COASTAL_RADAR'))).toBe('RADAR');
    expect(sensorOf(d('AIS_ENCOUNTER', 'AIS+COASTAL_RADAR'))).toBe('AIS+RADAR');
  });
});

describe('humanize', () => {
  it('keeps acronyms and lower-cases the rest', () => {
    expect(humanize('DARK_VESSEL_IEZ')).toBe('Dark vessel IEZ');
    expect(humanize('ENCOUNTER_AT_SEA')).toBe('Encounter at sea');
    expect(humanize('AIS_UNKNOWN_RESTRICTED')).toBe('AIS unknown restricted');
  });
});

describe('coord', () => {
  it('uses hemisphere letters', () => {
    expect(coord(6.501, -2.501)).toBe('6.5010°N 2.5010°W');
    expect(coord(-1, 1)).toBe('1.0000°S 1.0000°E');
    expect(coord(null, 1)).toBe('—');
  });
});

describe('ago', () => {
  const now = Date.parse('2026-12-07T12:00:00Z');
  it('shortens to the largest unit', () => {
    expect(ago('2026-12-07T11:59:30Z', now)).toBe('now');
    expect(ago('2026-12-07T11:15:00Z', now)).toBe('45m');
    expect(ago('2026-12-07T07:00:00Z', now)).toBe('5h');
    expect(ago('2026-12-04T12:00:00Z', now)).toBe('3d');
  });
});

describe('alertActionsFor', () => {
  it('mirrors AlertActionType.allowedFrom for analysts and admins', () => {
    expect(alertActionsFor('OPEN', 'ANALYST')).toEqual(['ACKNOWLEDGE', 'RESOLVE']);
    expect(alertActionsFor('ACKNOWLEDGED', 'ADMIN')).toEqual(['RESOLVE', 'REOPEN']);
    expect(alertActionsFor('RESOLVED', 'ANALYST')).toEqual(['REOPEN']);
  });

  it('gives officers no alert actions (POST /api/alerts/** is analyst+)', () => {
    expect(alertActionsFor('OPEN', 'OFFICER')).toEqual([]);
  });
});

describe('caseMovesFor', () => {
  it('follows the case flow', () => {
    expect(caseMovesFor('REPORTED', 'ANALYST', 'kofi', null)).toEqual(['VERIFIED', 'DISMISSED']);
    expect(caseMovesFor('VERIFIED', 'ADMIN', 'adwoa', 'ama')).toEqual(['ACTIONED', 'DISMISSED']);
    expect(caseMovesFor('ACTIONED', 'ANALYST', 'kofi', 'ama')).toEqual(['CLOSED']);
    expect(caseMovesFor('CLOSED', 'ADMIN', 'adwoa', null)).toEqual([]);
  });

  it('lets officers move only their own cases', () => {
    expect(caseMovesFor('REPORTED', 'OFFICER', 'ama', 'ama')).toEqual(['VERIFIED', 'DISMISSED']);
    expect(caseMovesFor('REPORTED', 'OFFICER', 'ama', 'kwame')).toEqual([]);
    expect(caseMovesFor('REPORTED', 'OFFICER', 'ama', null)).toEqual([]);
  });
});

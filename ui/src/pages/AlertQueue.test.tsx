import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { Alert } from '../api/types';
import { AlertQueue } from './AlertQueue';

const alert = (id: number, over: Partial<Alert> = {}): Alert => ({
  id, alertKey: `k${id}`, domain: 'FISHING', type: 'DARK_VESSEL_IEZ', severity: 'HIGH', status: 'OPEN',
  region: 'Greater Accra', district: null, lat: 5.5, lon: -0.2, zoneId: null,
  message: `alert ${id}`, occurrences: 1, firstSeen: new Date().toISOString(), lastSeen: new Date().toISOString(),
  ...over,
});

const props = (over: Partial<Parameters<typeof AlertQueue>[0]> = {}) => ({
  alerts: [alert(1), alert(2, { type: 'ENCOUNTER_AT_SEA', severity: 'MEDIUM', occurrences: 3 })],
  total: 2, loading: false, status: 'OPEN' as const, severity: undefined,
  onStatus: vi.fn(), onSeverity: vi.fn(), selectedId: null, onSelect: vi.fn(), fresh: new Set<number>(),
  ...over,
});

describe('AlertQueue', () => {
  it('lists alerts with readable types and occurrence counts', () => {
    render(<AlertQueue {...props()} />);
    expect(screen.getByText('Dark vessel IEZ')).toBeInTheDocument();
    expect(screen.getByText('Encounter at sea')).toBeInTheDocument();
    expect(screen.getByText('×3')).toBeInTheDocument();
  });

  it('selects on click and moves with the arrow keys', async () => {
    const p = props({ selectedId: 1 });
    render(<AlertQueue {...p} />);
    await userEvent.click(screen.getByText('alert 2'));
    expect(p.onSelect).toHaveBeenLastCalledWith(2);
    screen.getAllByRole('option')[0].focus();
    await userEvent.keyboard('{ArrowDown}');
    expect(p.onSelect).toHaveBeenLastCalledWith(2);
  });

  it('highlights alerts that arrived on the live feed', () => {
    render(<AlertQueue {...props({ fresh: new Set([2]) })} />);
    const [first, second] = screen.getAllByRole('option');
    expect(first).not.toHaveClass('fresh');
    expect(second).toHaveClass('fresh');
  });

  it('passes filter changes up', async () => {
    const p = props();
    render(<AlertQueue {...p} />);
    await userEvent.click(screen.getByRole('button', { name: 'RESOLVED' }));
    expect(p.onStatus).toHaveBeenCalledWith('RESOLVED');
    await userEvent.click(screen.getByRole('button', { name: 'HIGH' }));
    expect(p.onSeverity).toHaveBeenCalledWith('HIGH');
  });

  it('says so when nothing matches', () => {
    render(<AlertQueue {...props({ alerts: [], total: 0 })} />);
    expect(screen.getByText('NO ALERTS MATCH')).toBeInTheDocument();
  });
});

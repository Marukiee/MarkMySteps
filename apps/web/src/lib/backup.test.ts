import { beforeEach, describe, expect, it, vi } from 'vitest';
import { memoryStorage } from '../test/memoryStorage';

const mocks = vi.hoisted(() => ({ api: vi.fn() }));
vi.mock('@capacitor/core', () => ({ Capacitor: { isNativePlatform: () => false }, registerPlugin: () => ({}) }));
vi.mock('../api/client', () => ({ api: mocks.api }));
vi.mock('../i18n', () => ({ t: (k: string) => k }));

import { createBackup, restoreBackup, type Backup } from './backup';

const trip = {
  id: 't1',
  title: 'Japan',
  description: null,
  startDate: '2026-06-01',
  endDate: '2026-06-10',
  color: null,
  markerLng: null,
  markerLat: null,
  autoTrack: false,
  coverMediaId: null,
};

function backup(extra: Partial<Backup['trips'][number]> = {}, settings: Record<string, string> = {}): Backup {
  return {
    version: 1,
    createdAt: '',
    app: 'MarkMySteps',
    trips: [
      {
        trip: trip as never,
        stops: [{ id: 's1', name: 'Tokyo', nights: 2, travelMode: 'TRAIN', arrivalDate: '2026-06-01' } as never],
        media: [],
        notes: [{ id: 'n1', day: '2026-06-02', body: 'hello' }],
        points: [{ id: 'p1', latitude: 1, longitude: 2, recordedAt: '2026-06-02T10:00:00.000Z' }],
        ...extra,
      },
    ],
    settings,
  };
}

beforeEach(() => {
  vi.stubGlobal('localStorage', memoryStorage());
  mocks.api.mockReset().mockImplementation(async (path: string) => (path === '/trips' ? [] : undefined));
});

describe('restoreBackup settings', () => {
  it('writes only preference keys, never mode, server, session or queue keys', async () => {
    const hostile = {
      'mms.theme': 'dark',
      'mms.localMode': '1',
      'mms.server': 'https://evil.example',
      'mms.access': 'x',
      'mms.refresh': 'x',
      'mms.pending': '[{"path":"/trips/t1","method":"DELETE"}]',
      'mms.tracking.trip': 'x',
    };
    await restoreBackup(backup({}, hostile), { settings: true });
    expect(localStorage.getItem('mms.theme')).toBe('dark');
    for (const key of Object.keys(hostile).filter((k) => k !== 'mms.theme')) {
      expect(localStorage.getItem(key)).toBeNull();
    }
  });

  it('does not export session keys either', async () => {
    mocks.api.mockResolvedValue([]);
    localStorage.setItem('mms.theme', 'dark');
    localStorage.setItem('mms.localMode', '1');
    localStorage.setItem('mms.server', 'https://x');
    localStorage.setItem('mms.tracking.log', '[]');
    const out = await createBackup();
    expect(out.settings).toEqual({ 'mms.theme': 'dark' });
  });
});

describe('restoreBackup counters', () => {
  it('counts only the calls that worked', async () => {
    mocks.api.mockImplementation(async (path: string) => {
      if (path === '/trips') return [];
      if (path.endsWith('/stops') || path.endsWith('/points/batch') || path.endsWith('/notes')) {
        throw new Error('rate limited');
      }
      return undefined;
    });
    const result = await restoreBackup(backup());
    expect(result).toMatchObject({ tripsAdded: 1, stops: 0, points: 0, notes: 0 });
  });

  it('saves notes with PUT and counts them', async () => {
    const result = await restoreBackup(backup());
    expect(mocks.api).toHaveBeenCalledWith('/trips/t1/notes', {
      method: 'PUT',
      body: { day: '2026-06-02', body: 'hello' },
    });
    expect(result).toMatchObject({ stops: 1, points: 1, notes: 1 });
  });
});

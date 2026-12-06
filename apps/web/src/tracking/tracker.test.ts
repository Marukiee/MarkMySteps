import { beforeEach, describe, expect, it, vi } from 'vitest';
import { memoryStorage } from '../test/memoryStorage';

const mocks = vi.hoisted(() => {
  class ApiError extends Error {
    constructor(
      public readonly status: number,
      message: string,
    ) {
      super(message);
    }
  }
  return { ApiError, api: vi.fn(), peek: vi.fn(), remove: vi.fn() };
});

vi.mock('@capacitor/core', () => ({
  Capacitor: { isNativePlatform: () => false },
  registerPlugin: () => ({}),
}));
vi.mock('../api/client', () => ({ ApiError: mocks.ApiError, api: mocks.api }));
vi.mock('../i18n', () => ({ t: (k: string) => k }));
vi.mock('../lib/notify', () => ({ notify: vi.fn() }));
vi.mock('../lib/prefs', () => ({ getTrackingIntervalMin: () => 5 }));
vi.mock('./buffer', () => ({
  bufferPoint: vi.fn(),
  bufferedCount: async () => 0,
  peekPoints: mocks.peek,
  removePoints: mocks.remove,
}));

import { flush } from './tracker';

const point = (clientId: string, tripId: string) => ({
  clientId,
  tripId,
  recordedAt: '2026-06-01T10:00:00.000Z',
  latitude: 1,
  longitude: 2,
});

beforeEach(() => {
  vi.stubGlobal('localStorage', memoryStorage());
  vi.stubGlobal('navigator', { onLine: true });
  vi.stubGlobal('window', { setInterval, clearInterval, addEventListener: vi.fn(), removeEventListener: vi.fn() });
  mocks.api.mockReset();
  mocks.remove.mockReset().mockResolvedValue(undefined);
  mocks.peek.mockReset();
});

describe('flush', () => {
  it('drops the points of a trip that is gone and still uploads the next trip', async () => {
    mocks.peek.mockResolvedValue([point('a1', 'A'), point('b1', 'B')]);
    mocks.api.mockImplementation(async (path: string) => {
      if (path.includes('/A/')) throw new mocks.ApiError(404, 'gone');
      return undefined;
    });
    await flush();
    expect(mocks.api.mock.calls.map((c) => c[0])).toEqual(['/trips/A/points/batch', '/trips/B/points/batch']);
    expect(mocks.remove).toHaveBeenCalledWith(['a1']);
    expect(mocks.remove).toHaveBeenCalledWith(['b1']);
  });

  it('keeps the points of a trip that failed on the network and tries the next trip', async () => {
    mocks.peek.mockResolvedValue([point('a1', 'A'), point('b1', 'B')]);
    mocks.api.mockImplementation(async (path: string) => {
      if (path.includes('/A/')) throw new TypeError('offline');
      return undefined;
    });
    await flush();
    expect(mocks.remove).toHaveBeenCalledTimes(1);
    expect(mocks.remove).toHaveBeenCalledWith(['b1']);
  });
});

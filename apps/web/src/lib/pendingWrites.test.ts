import { beforeEach, describe, expect, it, vi } from 'vitest';
import { memoryStorage } from '../test/memoryStorage';

const mocks = vi.hoisted(() => ({ api: vi.fn() }));
vi.mock('../api/client', () => ({ api: mocks.api }));
vi.mock('./localMode', () => ({ isLocalMode: () => false }));

import { clearPendingWrites, enqueueWrite, flushPendingWrites, pendingWrites } from './pendingWrites';

beforeEach(() => {
  vi.stubGlobal('localStorage', memoryStorage());
  vi.stubGlobal('navigator', { onLine: true });
  vi.stubGlobal('crypto', { randomUUID: (() => { let n = 0; return () => `id${++n}`; })() });
  mocks.api.mockReset();
});

describe('flushPendingWrites', () => {
  it('keeps the whole queue when the session has expired (401)', async () => {
    enqueueWrite({ path: '/a', method: 'PATCH' });
    enqueueWrite({ path: '/b', method: 'PATCH' });
    mocks.api.mockRejectedValue(Object.assign(new Error('expired'), { status: 401 }));
    await flushPendingWrites();
    expect(pendingWrites()).toHaveLength(2);
    expect(mocks.api).toHaveBeenCalledTimes(1);
  });

  it('still drops an edit the server refuses outright (400)', async () => {
    enqueueWrite({ path: '/a', method: 'PATCH' });
    mocks.api.mockRejectedValue(Object.assign(new Error('bad'), { status: 400 }));
    await flushPendingWrites();
    expect(pendingWrites()).toHaveLength(0);
  });

  it('clearPendingWrites empties the queue', () => {
    enqueueWrite({ path: '/a', method: 'PATCH' });
    clearPendingWrites();
    expect(pendingWrites()).toEqual([]);
  });
});

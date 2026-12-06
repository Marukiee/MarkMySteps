import { beforeEach, describe, expect, it, vi } from 'vitest';

const mocks = vi.hoisted(() => ({
  order: [] as string[],
  clearPoints: vi.fn(),
  stopTracking: vi.fn(),
  clearDataCache: vi.fn(),
  clearThumbCache: vi.fn(),
  clearPendingWrites: vi.fn(),
}));
vi.mock('../tracking/buffer', () => ({ clearPoints: mocks.clearPoints }));
vi.mock('../tracking/tracker', () => ({ stopTracking: mocks.stopTracking }));
vi.mock('./offlineCache', () => ({
  clearDataCache: mocks.clearDataCache,
  clearThumbCache: mocks.clearThumbCache,
}));
vi.mock('./pendingWrites', () => ({ clearPendingWrites: mocks.clearPendingWrites }));

import { memoryStorage } from '../test/memoryStorage';
import { settleUnsent, wipeSessionData } from './sessionCleanup';

vi.stubGlobal('localStorage', memoryStorage());

beforeEach(() => {
  mocks.order.length = 0;
  mocks.clearPoints.mockReset().mockImplementation(async () => void mocks.order.push('points'));
  mocks.stopTracking.mockReset().mockImplementation(async () => void mocks.order.push('stop'));
  mocks.clearDataCache.mockReset().mockResolvedValue(undefined);
  mocks.clearThumbCache.mockReset().mockResolvedValue(undefined);
  mocks.clearPendingWrites.mockReset();
});

describe('wipeSessionData', () => {
  it('clears cache, queue, tracker and point buffer, the buffer after the tracker', async () => {
    await wipeSessionData();
    expect(mocks.clearDataCache).toHaveBeenCalled();
    expect(mocks.clearThumbCache).toHaveBeenCalled();
    expect(mocks.clearPendingWrites).toHaveBeenCalled();
    expect(mocks.order).toEqual(['stop', 'points']);
  });

  it('finishes even when steps fail', async () => {
    mocks.clearDataCache.mockRejectedValue(new Error('x'));
    mocks.stopTracking.mockRejectedValue(new Error('x'));
    mocks.clearPendingWrites.mockImplementation(() => {
      throw new Error('x');
    });
    await expect(wipeSessionData()).resolves.toBeUndefined();
    expect(mocks.clearPoints).toHaveBeenCalled();
  });

  it('does not start a second wipe while one runs', async () => {
    const a = wipeSessionData();
    const b = wipeSessionData();
    await Promise.all([a, b]);
    expect(mocks.stopTracking).toHaveBeenCalledTimes(1);
  });

  it('keeps queued edits and route points of a session the server ended', async () => {
    await wipeSessionData({ keepUnsentFor: 'u1' });
    expect(mocks.clearDataCache).toHaveBeenCalled();
    expect(mocks.stopTracking).toHaveBeenCalled();
    expect(mocks.clearPendingWrites).not.toHaveBeenCalled();
    expect(mocks.clearPoints).not.toHaveBeenCalled();
    expect(localStorage.getItem('mms.unsent.owner')).toBe('u1');
  });
});

describe('settleUnsent', () => {
  beforeEach(() => localStorage.clear());

  it('leaves kept edits and points for the same person', async () => {
    localStorage.setItem('mms.unsent.owner', 'u1');
    await settleUnsent('u1');
    expect(mocks.clearPendingWrites).not.toHaveBeenCalled();
    expect(mocks.clearPoints).not.toHaveBeenCalled();
    expect(localStorage.getItem('mms.unsent.owner')).toBeNull();
  });

  it('drops them when somebody else signs in', async () => {
    localStorage.setItem('mms.unsent.owner', 'u1');
    await settleUnsent('u2');
    expect(mocks.clearPendingWrites).toHaveBeenCalled();
    expect(mocks.clearPoints).toHaveBeenCalled();
  });

  it('does nothing when nothing was kept', async () => {
    await settleUnsent('u2');
    expect(mocks.clearPendingWrites).not.toHaveBeenCalled();
  });
});

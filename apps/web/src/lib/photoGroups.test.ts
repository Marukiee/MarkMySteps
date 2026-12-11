import { describe, expect, it, vi } from 'vitest';
import type { MediaItem } from '../api/types';

// The layer draws with MapLibre; the grouping itself needs none of it.
vi.mock('./mapgl', () => ({ default: {}, Map: class {} }));
vi.mock('../api/client', () => ({ fetchBlobUrl: () => Promise.resolve('') }));
vi.mock('./colors', () => ({ colorForUser: () => '#000' }));

const { PhotoLevels } = await import('./photoGroups');

function photo(id: string, takenAt: string, latitude: number, longitude: number): MediaItem {
  return { id, takenAt, latitude, longitude, assetType: 'IMAGE', userId: 'u1' } as unknown as MediaItem;
}

describe('PhotoLevels', () => {
  // Mark: ten photos at a train window and then ninety in Granada, an hour's drive apart. Zoomed out they are one
  // group of a hundred, and it stood at the train window, where the first photo was taken.
  const train = Array.from({ length: 10 }, (_, i) => photo(`t${i}`, `2026-08-14T09:0${i}:00Z`, 36.75, -3.52));
  const granada = Array.from({ length: 90 }, (_, i) =>
    photo(`g${i}`, `2026-08-14T12:${String(i % 60).padStart(2, '0')}:00Z`, 37.176, -3.588),
  );
  const levels = new PhotoLevels([...train, ...granada]);

  it('puts a group where most of its photos are', () => {
    const zoomedOut = levels.at(6);
    expect(zoomedOut).toHaveLength(1);
    expect(zoomedOut[0]!.members).toHaveLength(100);
    expect(zoomedOut[0]!.front.id.startsWith('g')).toBe(true);
  });

  it('keeps the big part still as it splits, the small part comes out of it', () => {
    const close = levels.at(12);
    expect(close).toHaveLength(2);
    const big = close.find((g) => g.members.length === 90)!;
    expect(big.front.id).toBe(levels.at(6)[0]!.front.id);
  });

  it('keeps the earliest photo in front among groups of one size', () => {
    const level = new PhotoLevels([photo('a', '2026-01-01T00:00:00Z', 10, 10), photo('b', '2026-01-02T00:00:00Z', 10, 10)]);
    expect(level.at(10)[0]!.front.id).toBe('a');
  });
});

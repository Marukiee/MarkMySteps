import { beforeEach, describe, expect, it, vi } from 'vitest';
import { newSince, rememberNewest } from './newestSeen';
import { memoryStorage } from '../test/memoryStorage';

beforeEach(() => vi.stubGlobal('localStorage', memoryStorage()));

describe('newest photo seen', () => {
  it('is new only when it was taken after the newest one of the visit before', () => {
    const photos = [{ takenAt: '2026-12-19T10:00:00.000Z' }, { takenAt: '2026-12-20T10:00:00.000Z' }];
    expect(newSince(photos, '2026-12-19T10:00:00.000Z')).toBe(true);
    expect(newSince(photos, '2026-12-20T10:00:00.000Z')).toBe(false);
    expect(newSince([], '2026-12-20T10:00:00.000Z')).toBe(false);
  });

  it('never goes back: a list that came in short does not make old photos new again', () => {
    rememberNewest('k', '2026-12-20T10:00:00.000Z');
    rememberNewest('k', '2026-12-18T10:00:00.000Z');
    expect(localStorage.getItem('k')).toBe('2026-12-20T10:00:00.000Z');
    rememberNewest('k', '2026-12-21T10:00:00.000Z');
    expect(localStorage.getItem('k')).toBe('2026-12-21T10:00:00.000Z');
  });
});

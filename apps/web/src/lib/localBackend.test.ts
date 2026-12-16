import { beforeEach, describe, expect, it, vi } from 'vitest';

// An in-memory stand-in for the IndexedDB store.
const stores = vi.hoisted(() => ({ data: {} as Record<string, Map<string, any>> }));
vi.mock('./localDb', () => {
  const table = (name: string) => (stores.data[name] ??= new Map());
  return {
    dbAll: async (n: string) => [...table(n).values()],
    dbByTrip: async (n: string, tripId: string) => [...table(n).values()].filter((r) => r.tripId === tripId),
    dbDelete: async (n: string, id: string) => void table(n).delete(id),
    dbDeleteMany: async (n: string, ids: string[]) => ids.forEach((id) => table(n).delete(id)),
    dbGet: async (n: string, id: string) => table(n).get(id),
    dbPut: async (n: string, row: any) => void table(n).set(row.id, row),
    dbPutMany: async (n: string, rows: any[]) => rows.forEach((r) => table(n).set(r.id, r)),
  };
});
// The words need a DOM; the tests only care that a text is produced.
vi.mock('../i18n', () => ({ t: (key: string) => key }));
vi.mock('./gallery', () => ({ mediaSrc: () => '', queryGallery: async () => [], requestGalleryPermission: async () => true }));

import { memoryStorage } from '../test/memoryStorage';
import { localRequest } from './localBackend';

const trip = {
  id: 't1',
  title: 'Japan',
  description: null,
  startDate: '2026-06-01',
  endDate: '2026-06-10',
  coverMediaId: null,
  autoTrack: false,
  color: null,
  markerLng: null,
  markerLat: null,
  ownerId: 'local',
  createdAt: '',
  updatedAt: '',
};

beforeEach(() => {
  vi.stubGlobal('localStorage', memoryStorage());
  stores.data = {};
  stores.data.trips = new Map([['t1', { ...trip }]]);
  stores.data.media = new Map([
    ['m1', { id: 'm1', tripId: 't1', takenAt: '2026-06-03T10:00:00.000Z' }],
  ]);
});

describe('PATCH /trips/:id validation', () => {
  it('rejects an empty title and dates and keeps the media', async () => {
    await expect(
      localRequest('/trips/t1', { method: 'PATCH', body: { title: '', startDate: '', endDate: '', autoTrack: false } }),
    ).rejects.toMatchObject({ status: 400 });
    expect(stores.data.media!.size).toBe(1);
    expect(stores.data.trips!.get('t1').title).toBe('Japan');
  });

  it('rejects an invalid date and an end before the start', async () => {
    await expect(
      localRequest('/trips/t1', { method: 'PATCH', body: { startDate: 'nonsense' } }),
    ).rejects.toMatchObject({ status: 400 });
    await expect(
      localRequest('/trips/t1', { method: 'PATCH', body: { endDate: '2026-05-01' } }),
    ).rejects.toMatchObject({ status: 400 });
    expect(stores.data.media!.size).toBe(1);
  });

  it('still accepts a good edit', async () => {
    await localRequest('/trips/t1', { method: 'PATCH', body: { title: 'Kyoto', endDate: '2026-06-12' } });
    expect(stores.data.trips!.get('t1')).toMatchObject({ title: 'Kyoto', endDate: '2026-06-12' });
  });
});

describe('notes', () => {
  it('PUT returns the sorted list, as the server does', async () => {
    await localRequest('/trips/t1/notes', { method: 'PUT', body: { day: '2026-06-02', body: 'b' } });
    const list = await localRequest<{ day: string; body: string }[]>('/trips/t1/notes', {
      method: 'PUT',
      body: { day: '2026-06-01', body: 'a' },
    });
    expect(Array.isArray(list)).toBe(true);
    expect(list.map((n) => n.day)).toEqual(['2026-06-01', '2026-06-02']);
  });

  it('PUT on the same day updates instead of adding', async () => {
    await localRequest('/trips/t1/notes', { method: 'PUT', body: { day: '2026-06-02', body: 'b' } });
    const list = await localRequest<{ body: string }[]>('/trips/t1/notes', {
      method: 'PUT',
      body: { day: '2026-06-02', body: 'c' },
    });
    expect(list).toHaveLength(1);
    expect(list[0]!.body).toBe('c');
  });

  it('POST keeps returning one note', async () => {
    const note = await localRequest<{ body: string }>('/trips/t1/notes', {
      method: 'POST',
      body: { day: '2026-06-02', body: 'x' },
    });
    expect(note.body).toBe('x');
  });
});

describe('photo stories', () => {
  it('every photo says whether it has a story', async () => {
    const list = await localRequest<{ id: string; caption: string | null }[]>('/trips/t1/media');
    expect(list[0]).toMatchObject({ id: 'm1', caption: null });
  });

  it('PUT saves a story and the list carries it', async () => {
    const saved = await localRequest<{ id: string; caption: string | null }>('/trips/t1/media/m1/caption', {
      method: 'PUT',
      body: { body: 'Rain on the roof.\n\nThen tea.' },
    });
    expect(saved).toEqual({ id: 'm1', caption: 'Rain on the roof.\n\nThen tea.' });
    const list = await localRequest<{ caption: string | null }[]>('/trips/t1/media');
    expect(list[0]!.caption).toBe('Rain on the roof.\n\nThen tea.');
  });

  it('an empty text takes the story away', async () => {
    await localRequest('/trips/t1/media/m1/caption', { method: 'PUT', body: { body: 'x' } });
    const saved = await localRequest<{ caption: string | null }>('/trips/t1/media/m1/caption', {
      method: 'PUT',
      body: { body: '   ' },
    });
    expect(saved.caption).toBeNull();
    expect(stores.data.media!.get('m1').caption).toBeNull();
  });

  it('refuses more than 1000 characters and an unknown photo', async () => {
    await expect(
      localRequest('/trips/t1/media/m1/caption', { method: 'PUT', body: { body: 'a'.repeat(1001) } }),
    ).rejects.toMatchObject({ status: 400 });
    await expect(
      localRequest('/trips/t1/media/nope/caption', { method: 'PUT', body: { body: 'a' } }),
    ).rejects.toMatchObject({ status: 404 });
    expect(stores.data.media!.get('m1').caption).toBeUndefined();
  });
});

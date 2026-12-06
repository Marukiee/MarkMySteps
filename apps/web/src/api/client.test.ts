import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { memoryStorage } from '../test/memoryStorage';

vi.mock('@capacitor/core', () => ({ Capacitor: { isNativePlatform: () => false } }));
vi.mock('../config', () => ({ DEFAULT_SERVER_URL: '' }));
vi.mock('../lib/gallery', () => ({ mediaSrc: (x: string) => x }));
vi.mock('../lib/offlineCache', () => ({
  cacheGetJson: async () => null,
  cachePutJson: async () => undefined,
  thumbCacheMatch: async () => null,
  thumbCachePut: async () => undefined,
}));
vi.mock('../i18n', () => ({
  getLang: () => 'en',
  hasKey: () => false,
  t: (k: string) => k,
  tDynamic: (k: string) => k,
}));

import { api } from './client';

const reply = (status: number, body: unknown = {}) =>
  new Response(status === 204 ? null : JSON.stringify(body), { status });

beforeEach(() => {
  vi.stubGlobal('localStorage', memoryStorage());
  vi.stubGlobal('window', { setTimeout: (fn: () => void) => setTimeout(fn, 0) });
});
afterEach(() => vi.unstubAllGlobals());

describe('transient retries', () => {
  it('does not repeat a POST that got a 504', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(reply(504)).mockResolvedValue(reply(200));
    vi.stubGlobal('fetch', fetchMock);
    await expect(api('/trips/x/comments', { method: 'POST', body: {} })).rejects.toMatchObject({ status: 504 });
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('repeats a GET that got a 504', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(reply(504)).mockResolvedValue(reply(200, { ok: 1 }));
    vi.stubGlobal('fetch', fetchMock);
    await expect(api('/trips')).resolves.toEqual({ ok: 1 });
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('still repeats a POST that got a 503', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(reply(503)).mockResolvedValue(reply(200, { ok: 1 }));
    vi.stubGlobal('fetch', fetchMock);
    await expect(api('/trips', { method: 'POST', body: {} })).resolves.toEqual({ ok: 1 });
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });
});

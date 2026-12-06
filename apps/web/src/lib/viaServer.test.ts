import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { memoryStorage } from '../test/memoryStorage';

vi.stubGlobal('localStorage', memoryStorage());
vi.mock('../api/client', () => ({ getAccessToken: () => localStorage.getItem('t'), getServerBase: () => 'https://mine' }));
vi.mock('./localMode', () => ({ isLocalMode: () => false }));

import { fetchViaServer } from './viaServer';

describe('fetchViaServer', () => {
  const calls: string[] = [];
  beforeEach(() => {
    calls.length = 0;
    vi.stubGlobal('localStorage', memoryStorage());
    localStorage.setItem('t', 'token');
  });
  afterEach(() => vi.unstubAllGlobals());

  it('asks your own server first, with the session', async () => {
    vi.stubGlobal('fetch', vi.fn(async (u: string) => (calls.push(u), new Response('{}', { status: 200 }))));
    await fetchViaServer('https://photon.komoot.io/reverse?lat=1&lon=2');
    expect(calls).toEqual(['https://mine/api/proxy/places/reverse?lat=1&lon=2']);
  });

  it('asks directly when your server does not answer', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (u: string) => {
        calls.push(String(u));
        if (String(u).startsWith('https://mine')) throw new TypeError('offline');
        return new Response('{}', { status: 200 });
      }),
    );
    await fetchViaServer('https://api.open-meteo.com/v1/forecast?latitude=1');
    expect(calls).toEqual([
      'https://mine/api/proxy/weather/forecast?latitude=1',
      'https://api.open-meteo.com/v1/forecast?latitude=1',
    ]);
  });

  it('asks directly when your server has no relay yet (404)', async () => {
    vi.stubGlobal('fetch', vi.fn(async (u: string) => (calls.push(String(u)), new Response('', { status: String(u).startsWith('https://mine') ? 404 : 200 }))));
    await fetchViaServer('https://photon.komoot.io/api/?q=Oslo');
    expect(calls).toHaveLength(2);
  });
});

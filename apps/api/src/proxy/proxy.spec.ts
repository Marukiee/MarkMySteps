import { UnauthorizedException } from '@nestjs/common';
import { ProxyController } from './proxy.controller';
import { ProxyService } from './proxy.service';

class TestProxy extends ProxyService {
  clock = 1_000_000;
  protected override now(): number {
    return this.clock;
  }
}

describe('ProxyService', () => {
  const realFetch = global.fetch;
  let calls: string[];
  beforeEach(() => {
    calls = [];
    global.fetch = jest.fn(async (url: string | URL | Request) => {
      calls.push(String(url));
      return new Response('{"ok":true}', { status: 200, headers: { 'content-type': 'application/json' } });
    }) as unknown as typeof fetch;
  });
  afterEach(() => {
    global.fetch = realFetch;
  });

  it('asks upstream once for the same question, also when several devices ask at the same moment', async () => {
    const proxy = new TestProxy();
    await Promise.all([proxy.get('reverse', 'lat=52.37&lon=4.9'), proxy.get('reverse', 'lat=52.37&lon=4.9')]);
    await proxy.get('reverse', 'lat=52.37&lon=4.9');
    expect(calls).toEqual(['https://photon.komoot.io/reverse?lat=52.37&lon=4.9']);
  });

  it('asks a forecast again after half an hour, but keeps a past day', async () => {
    const proxy = new TestProxy();
    await proxy.get('forecast', 'latitude=1&longitude=2');
    await proxy.get('archive', 'latitude=1&longitude=2&start_date=2025-01-01');
    proxy.clock += 31 * 60 * 1000;
    await proxy.get('forecast', 'latitude=1&longitude=2');
    await proxy.get('archive', 'latitude=1&longitude=2&start_date=2025-01-01');
    expect(calls.filter((c) => c.includes('forecast'))).toHaveLength(2);
    expect(calls.filter((c) => c.includes('archive'))).toHaveLength(1);
  });

  it('never keeps a failed answer', async () => {
    global.fetch = jest.fn(async () => new Response('busy', { status: 503 })) as unknown as typeof fetch;
    const proxy = new TestProxy();
    await proxy.get('search', 'q=Oslo');
    await proxy.get('search', 'q=Oslo');
    expect(global.fetch).toHaveBeenCalledTimes(2);
  });
});

describe('ProxyController', () => {
  it('is no open relay: without a session or a share link it answers 401', async () => {
    const jwt = { verifyAsync: jest.fn(async () => { throw new Error('bad'); }) };
    const share = { verifyToken: jest.fn(async () => { throw new Error('bad'); }) };
    const controller = new ProxyController({ get: jest.fn() } as never, jwt as never, share as never);
    const req = { url: '/api/proxy/places/reverse?lat=1&lon=2' };
    await expect(
      controller.relay('places', 'reverse', req as never, {} as never, 'Bearer made-up', undefined),
    ).rejects.toThrow(UnauthorizedException);
  });
});

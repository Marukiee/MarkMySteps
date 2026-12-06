import { SessionThrottlerGuard } from './session-throttler.guard';

function build(verify: (token: string) => Promise<object>) {
  // The base class only needs its constructor arguments for canActivate; the
  // tracker is all that is under test here.
  const guard = new SessionThrottlerGuard({ throttlers: [] } as any, {} as any, {} as any);
  (guard as any).jwt = { verifyAsync: jest.fn(verify) };
  return guard;
}

const tracker = (guard: SessionThrottlerGuard, req: object) => (guard as any).getTracker(req) as Promise<string>;

const accessToken = 'good';
const verify = async (token: string) => {
  if (token === accessToken) return { sub: 'user-1', email: 'a@b.c' };
  if (token === 'share') return { scope: 'share', slug: 's', tripId: 't' };
  throw new Error('invalid');
};

describe('SessionThrottlerGuard', () => {
  it('counts two different unverifiable bearer tokens from one address together', async () => {
    const guard = build(verify);
    const a = await tracker(guard, { ip: '1.2.3.4', headers: { authorization: 'Bearer junk-1' } });
    const b = await tracker(guard, { ip: '1.2.3.4', headers: { authorization: 'Bearer junk-2' } });
    expect(a).toBe('ip:1.2.3.4');
    expect(b).toBe(a);
  });

  it('keys a real access token on the session', async () => {
    const guard = build(verify);
    const key = await tracker(guard, { ip: '1.2.3.4', headers: { authorization: `Bearer ${accessToken}` } });
    expect(key).toMatch(/^session:/);
  });

  it('does not treat a token with a scope (share, video) as a session', async () => {
    const guard = build(verify);
    const key = await tracker(guard, { ip: '1.2.3.4', headers: { authorization: 'Bearer share' } });
    expect(key).toBe('ip:1.2.3.4');
  });

  it('counts per address when there is no token', async () => {
    const guard = build(verify);
    expect(await tracker(guard, { ips: ['9.9.9.9'], ip: '1.1.1.1', headers: {} })).toBe('ip:9.9.9.9');
  });
});

import { Reflector } from '@nestjs/core';
import { AllowPending } from '../decorators/allow-pending.decorator';
import { JwtAuthGuard } from './jwt-auth.guard';

function build(found: { status: string } | null = { status: 'APPROVED' }, payload: object = { sub: 'user-1', email: 'a@b.c' }) {
  const jwt = { verifyAsync: jest.fn(async () => payload) };
  const prisma = { user: { findUnique: jest.fn(async () => found) } };
  const reflector = new Reflector();
  const guard = new JwtAuthGuard(jwt as any, reflector, prisma as any);
  return { guard, prisma, jwt };
}

const ctx = (handler: () => void = function handler() {}) =>
  ({
    switchToHttp: () => ({ getRequest: () => ({ headers: { authorization: 'Bearer t' } }) }),
    getHandler: () => handler,
    getClass: () => class Controller {},
  }) as any;

const status = (promise: Promise<unknown>) =>
  promise.then(
    () => 200,
    (err: { getStatus?: () => number }) => err.getStatus?.() ?? 500,
  );

describe('JwtAuthGuard account check', () => {
  beforeEach(() => jest.useFakeTimers());
  afterEach(() => jest.useRealTimers());

  it('lets an approved account through', async () => {
    const { guard } = build();
    expect(await status(guard.canActivate(ctx()))).toBe(200);
  });

  it('refuses a token whose account has since been rejected', async () => {
    const { guard } = build({ status: 'REJECTED' });
    expect(await status(guard.canActivate(ctx()))).toBe(401);
  });

  it('refuses a token whose account was deleted', async () => {
    const { guard } = build(null);
    expect(await status(guard.canActivate(ctx()))).toBe(401);
  });

  it('asks the database once per half minute per account', async () => {
    const { guard, prisma } = build();
    await guard.canActivate(ctx());
    await guard.canActivate(ctx());
    expect(prisma.user.findUnique).toHaveBeenCalledTimes(1);
    jest.advanceTimersByTime(31_000);
    await guard.canActivate(ctx());
    expect(prisma.user.findUnique).toHaveBeenCalledTimes(2);
  });

  it('still refuses a pending token on a route that does not allow it', async () => {
    const { guard } = build({ status: 'PENDING' }, { sub: 'user-1', email: 'a@b.c', pending: true });
    expect(await status(guard.canActivate(ctx()))).toBe(403);
  });

  it('lets a rejected waiting account ask its own status, so the app can tell it', async () => {
    const { guard } = build({ status: 'REJECTED' }, { sub: 'user-1', email: 'a@b.c', pending: true });
    const handler = function handler() {};
    AllowPending()(handler as any, 'x', { value: handler } as any);
    expect(await status(guard.canActivate(ctx(handler)))).toBe(200);
  });
});

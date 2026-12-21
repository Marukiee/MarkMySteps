import * as argon2 from 'argon2';
import { ShareService } from './share.service';

const PASSWORD = 'Koffie-Zeppelin-Maanlicht-91';

/** A jwt that really signs and verifies the payload, without a key. */
function fakeJwt() {
  return {
    signAsync: jest.fn(async (payload: object) => `t:${JSON.stringify(payload)}`),
    verifyAsync: jest.fn(async (token: string) => {
      if (!token.startsWith('t:')) throw new Error('bad');
      return JSON.parse(token.slice(2));
    }),
  };
}

async function build() {
  let link: Record<string, unknown> = {
    id: 'link-1',
    slug: 'slug-1',
    tripId: 'trip-1',
    passwordHash: await argon2.hash(PASSWORD, { type: argon2.argon2id }),
    passwordEnc: 'enc',
    createdAt: new Date(),
    trip: { title: 'Trip' },
  };
  const prisma = {
    shareLink: {
      findUnique: jest.fn(async () => link),
      findFirst: jest.fn(async () => link),
      update: jest.fn(async ({ data }: { data: object }) => {
        link = { ...link, ...data };
        return link;
      }),
    },
  };
  const trips = { getForMember: jest.fn(async () => ({ ownerId: 'owner-1', members: [] })) };
  const crypto = { encrypt: (v: string) => `enc:${v}`, decrypt: (v: string) => v };
  const service = new ShareService(prisma as any, trips as any, fakeJwt() as any, crypto as any);
  return { service, prisma };
}

const status = (promise: Promise<unknown>) =>
  promise.then(
    () => 200,
    (err: { getStatus?: () => number }) => err.getStatus?.() ?? 500,
  );

describe('ShareService password changes', () => {
  it('accepts a session token while the password is unchanged', async () => {
    const { service } = await build();
    const { token } = await service.createSession('slug-1', PASSWORD);
    await expect(service.verifyToken(token)).resolves.toMatchObject({ slug: 'slug-1' });
  });

  it('rejects a session token after the password was changed', async () => {
    const { service } = await build();
    const { token } = await service.createSession('slug-1', PASSWORD);
    await service.setPassword('trip-1', 'owner-1', 'link-1', 'Een-Ander-Wachtwoord-77');
    expect(await status(service.verifyToken(token))).toBe(401);
  });

  it('rejects a session token after the password was removed', async () => {
    const { service } = await build();
    const { token } = await service.createSession('slug-1', PASSWORD);
    await service.setPassword('trip-1', 'owner-1', 'link-1', null);
    expect(await status(service.verifyToken(token))).toBe(401);
  });

  it('keeps tokens of a link without a password working', async () => {
    const { service } = await build();
    await service.setPassword('trip-1', 'owner-1', 'link-1', null);
    const { token } = await service.createSession('slug-1');
    await expect(service.verifyToken(token)).resolves.toMatchObject({ slug: 'slug-1' });
  });

  it('rejects an old token on a link that got a password afterwards', async () => {
    const { service } = await build();
    await service.setPassword('trip-1', 'owner-1', 'link-1', null);
    const { token } = await service.createSession('slug-1');
    await service.setPassword('trip-1', 'owner-1', 'link-1', PASSWORD);
    expect(await status(service.verifyToken(token))).toBe(401);
  });
});

describe('ShareService unlock attempts', () => {
  beforeEach(() => jest.useFakeTimers());
  afterEach(() => jest.useRealTimers());

  it('locks a link after ten wrong passwords, even for the right one, until the lock ends', async () => {
    const { service } = await build();
    for (let i = 0; i < 10; i++) {
      expect(await status(service.createSession('slug-1', `wrong-${i}`))).toBe(401);
    }
    expect(await status(service.createSession('slug-1', PASSWORD))).toBe(429);
    jest.advanceTimersByTime(16 * 60_000);
    expect(await status(service.createSession('slug-1', PASSWORD))).toBe(200);
  });

  it('a right password before the limit resets the count', async () => {
    const { service } = await build();
    for (let i = 0; i < 9; i++) await status(service.createSession('slug-1', `wrong-${i}`));
    expect(await status(service.createSession('slug-1', PASSWORD))).toBe(200);
    for (let i = 0; i < 9; i++) await status(service.createSession('slug-1', `wrong-${i}`));
    expect(await status(service.createSession('slug-1', PASSWORD))).toBe(200);
  });

  it('an app that keeps sending the old password, or none, does not lock the link for the others', async () => {
    const { service } = await build();
    for (let i = 0; i < 40; i++) {
      expect(await status(service.createSession('slug-1', 'the-old-one'))).toBe(401);
      expect(await status(service.createSession('slug-1'))).toBe(401);
    }
    expect(await status(service.createSession('slug-1', PASSWORD))).toBe(200);
  });

  it('a password that was wrong before works at once when the owner makes it the new one', async () => {
    const { service } = await build();
    expect(await status(service.createSession('slug-1', 'Een-Ander-Wachtwoord-77'))).toBe(401);
    await service.setPassword('trip-1', 'owner-1', 'link-1', 'Een-Ander-Wachtwoord-77');
    expect(await status(service.createSession('slug-1', 'Een-Ander-Wachtwoord-77'))).toBe(200);
  });
});

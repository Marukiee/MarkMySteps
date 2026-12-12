import { ConflictException, ForbiddenException } from '@nestjs/common';
import * as argon2 from 'argon2';
import { UsersService } from './users.service';

async function build(role: 'ADMIN' | 'USER', otherAdmins: number) {
  const passwordHash = await argon2.hash('juist wachtwoord', { type: argon2.argon2id });
  const tx = {
    trip: { findMany: jest.fn(async () => []), update: jest.fn(async () => ({})) },
    tripMember: { update: jest.fn(async () => ({})) },
    user: { delete: jest.fn(async () => ({})) },
  };
  const prisma = {
    user: {
      findUniqueOrThrow: jest.fn(async () => ({ id: 'me', role, passwordHash })),
      count: jest.fn(async () => otherAdmins),
    },
    $transaction: jest.fn(async (fn: (t: typeof tx) => Promise<unknown>) => fn(tx)),
  };
  return { service: new UsersService(prisma as never), tx, prisma };
}

describe('UsersService.deleteOwnAccount', () => {
  it('deletes the account with the right password', async () => {
    const { service, tx } = await build('USER', 0);
    await service.deleteOwnAccount('me', 'juist wachtwoord');
    expect(tx.user.delete).toHaveBeenCalledWith({ where: { id: 'me' } });
  });

  it('refuses a wrong password with 403, not 401, and deletes nothing', async () => {
    const { service, tx } = await build('USER', 0);
    await expect(service.deleteOwnAccount('me', 'fout')).rejects.toBeInstanceOf(ForbiddenException);
    expect(tx.user.delete).not.toHaveBeenCalled();
  });

  it('refuses the last admin of the server', async () => {
    const { service, tx } = await build('ADMIN', 0);
    await expect(service.deleteOwnAccount('me', 'juist wachtwoord')).rejects.toBeInstanceOf(ConflictException);
    expect(tx.user.delete).not.toHaveBeenCalled();
  });

  it('lets an admin go when another admin stays', async () => {
    const { service, tx, prisma } = await build('ADMIN', 1);
    await service.deleteOwnAccount('me', 'juist wachtwoord');
    expect(prisma.user.count).toHaveBeenCalledWith({ where: { role: 'ADMIN', id: { not: 'me' } } });
    expect(tx.user.delete).toHaveBeenCalled();
  });
});

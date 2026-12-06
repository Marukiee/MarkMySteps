import { AdminService } from './admin.service';

function build(owned: { id: string; members: { userId: string }[] }[]) {
  const tx = {
    trip: { findMany: jest.fn(async () => owned), update: jest.fn(async () => ({})) },
    tripMember: { update: jest.fn(async () => ({})) },
    user: { delete: jest.fn(async () => ({})) },
  };
  const prisma = {
    user: { findUnique: jest.fn(async () => ({ id: 'gone' })) },
    $transaction: jest.fn(async (fn: (t: typeof tx) => Promise<unknown>) => fn(tx)),
  };
  const service = new AdminService(prisma as never, {} as never);
  return { service, tx };
}

describe('AdminService.deleteUser', () => {
  it('hands a trip with other companions to the one who has been on it longest', async () => {
    const { service, tx } = build([{ id: 't1', members: [{ userId: 'sanne' }] }]);
    await service.deleteUser('gone', 'admin');
    expect(tx.trip.update).toHaveBeenCalledWith({ where: { id: 't1' }, data: { ownerId: 'sanne' } });
    expect(tx.tripMember.update).toHaveBeenCalledWith({
      where: { tripId_userId: { tripId: 't1', userId: 'sanne' } },
      data: { role: 'OWNER' },
    });
    expect(tx.user.delete).toHaveBeenCalledWith({ where: { id: 'gone' } });
  });

  it('leaves a trip nobody else travelled on to go with the account', async () => {
    const { service, tx } = build([{ id: 't2', members: [] }]);
    await service.deleteUser('gone', 'admin');
    expect(tx.trip.update).not.toHaveBeenCalled();
    expect(tx.user.delete).toHaveBeenCalled();
  });
});

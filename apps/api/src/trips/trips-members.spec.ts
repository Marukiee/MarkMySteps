import { TripsService } from './trips.service';

function build() {
  const prisma = {
    mediaRef: { deleteMany: jest.fn((args: unknown) => ({ op: 'mediaRef.deleteMany', args })) },
    tripMember: { delete: jest.fn((args: unknown) => ({ op: 'tripMember.delete', args })) },
    $transaction: jest.fn(async (ops: unknown[]) => ops),
  };
  const service = new TripsService(prisma as never, {} as never);
  jest
    .spyOn(service, 'getForMember')
    .mockResolvedValue({ id: 't1', ownerId: 'owner', members: [] } as never);
  return { service, prisma };
}

describe('TripsService.removeMember', () => {
  it("takes the removed person's photos out of the trip, together with the membership", async () => {
    const { service, prisma } = build();
    await service.removeMember('t1', 'owner', 'friend');
    expect(prisma.mediaRef.deleteMany).toHaveBeenCalledWith({ where: { tripId: 't1', userId: 'friend' } });
    expect(prisma.$transaction).toHaveBeenCalledWith([
      { op: 'mediaRef.deleteMany', args: { where: { tripId: 't1', userId: 'friend' } } },
      { op: 'tripMember.delete', args: { where: { tripId_userId: { tripId: 't1', userId: 'friend' } } } },
    ]);
  });

  it('does the same when somebody leaves on their own', async () => {
    const { service, prisma } = build();
    await service.removeMember('t1', 'friend', 'friend');
    expect(prisma.mediaRef.deleteMany).toHaveBeenCalledWith({ where: { tripId: 't1', userId: 'friend' } });
  });
});

import { NotFoundException } from '@nestjs/common';
import { TripsService } from './trips.service';

function build() {
  const prisma = {
    user: {
      findMany: jest.fn(async () => [
        { id: 'friend', username: 'friend' },
        { id: 'owner', username: 'owner' },
      ]),
    },
    tripMember: {
      createMany: jest.fn(async () => ({ count: 1 })),
      updateMany: jest.fn(async () => ({ count: 1 })),
      deleteMany: jest.fn(async () => ({ count: 1 })),
    },
    trip: { findFirst: jest.fn(async () => null), findMany: jest.fn(async () => []) },
  };
  const notifications = { tripAdded: jest.fn(async () => undefined) };
  const service = new TripsService(prisma as never, notifications as never);
  return { service, prisma, notifications };
}

describe('trip invitations', () => {
  it('puts somebody on a trip only as an invitation, never as a member right away', async () => {
    const { service, prisma } = build();
    jest.spyOn(service, 'getForMember').mockResolvedValue({ id: 't1', ownerId: 'owner', members: [] } as never);
    await service.addMembersByUsername('t1', 'owner', ['friend']);
    expect(prisma.tripMember.createMany).toHaveBeenCalledWith({
      data: [{ tripId: 't1', userId: 'friend', role: 'MEMBER', seen: false, pending: true }],
      skipDuplicates: true,
    });
  });

  it('shows the cover of the trip, else its first photo, and its colour for when it has neither', async () => {
    const { service, prisma } = build();
    const trip = (id: string, coverMediaId: string | null, photos: string[]) => ({
      trip: { id, title: id, color: '#1f7a70', coverMediaId, mediaRefs: photos.map((p) => ({ id: p })), owner: { displayName: 'Sanne' } },
    });
    Object.assign(prisma.tripMember, {
      findMany: jest.fn(async () => [trip('chosen', 'c1', ['p1']), trip('first', null, ['p1']), trip('empty', null, [])]),
    });
    Object.assign(prisma, { mediaRef: { findMany: jest.fn(async () => [{ id: 'c1' }]) } });
    const rows = await service.listUnseenMemberships('friend');
    expect(rows.map((r) => r.coverId)).toEqual(['c1', 'p1', null]);
    expect(rows.map((r) => r.color)).toEqual(['#1f7a70', '#1f7a70', '#1f7a70']);
  });

  it('accepting turns the invitation into a membership', async () => {
    const { service, prisma } = build();
    jest.spyOn(service, 'getForMember').mockResolvedValue({ id: 't1' } as never);
    await service.acceptInvite('t1', 'friend');
    expect(prisma.tripMember.updateMany).toHaveBeenCalledWith({
      where: { tripId: 't1', userId: 'friend', pending: true },
      data: { pending: false, seen: true },
    });
  });

  it('declining takes the invitation away, and only an open one', async () => {
    const { service, prisma } = build();
    await service.declineInvite('t1', 'friend');
    expect(prisma.tripMember.deleteMany).toHaveBeenCalledWith({ where: { tripId: 't1', userId: 'friend', pending: true } });
    prisma.tripMember.deleteMany.mockResolvedValueOnce({ count: 0 });
    await expect(service.declineInvite('t1', 'friend')).rejects.toThrow(NotFoundException);
  });

  it('an open invitation gives no access to the trip', async () => {
    const { service, prisma } = build();
    await expect(service.getForMember('t1', 'friend')).rejects.toThrow(NotFoundException);
    expect(prisma.trip.findFirst).toHaveBeenCalledWith(
      expect.objectContaining({ where: { id: 't1', members: { some: { userId: 'friend', pending: false } } } }),
    );
  });

  it('the trip list holds only trips you accepted', async () => {
    const { service, prisma } = build();
    await service.listForUser('friend');
    expect(prisma.trip.findMany).toHaveBeenCalledWith(
      expect.objectContaining({ where: { members: { some: { userId: 'friend', pending: false } } } }),
    );
  });
});

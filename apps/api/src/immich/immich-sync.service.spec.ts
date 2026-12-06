import { TripRole } from '@prisma/client';
import { ImmichSyncService } from './immich-sync.service';

const TRIP = {
  id: 't1',
  startDate: new Date('2026-06-01T00:00:00Z'),
  endDate: new Date('2026-06-10T00:00:00Z'),
  coverMediaId: null,
  members: [{ userId: 'u1', role: TripRole.OWNER }],
};

/** A Prisma stand-in: every model answers with empty results unless a test says otherwise. */
function fakePrisma(existingRefs: { id: string }[]) {
  const deleteMany = jest.fn(async () => ({ count: 0 }));
  const model = () => ({
    findMany: jest.fn(async () => []),
    findUnique: jest.fn(async () => null),
    findFirst: jest.fn(async () => null),
    createMany: jest.fn(async () => ({ count: 0 })),
    updateMany: jest.fn(async () => ({ count: 0 })),
    update: jest.fn(async () => ({})),
    deleteMany,
  });
  const mediaRef = {
    ...model(),
    findMany: jest.fn(async () =>
      existingRefs.map((r) => ({ ...r, tripId: 't1', userId: 'u1', takenAt: new Date(), assetType: 'IMAGE' })),
    ),
  };
  const prisma = new Proxy(
    {
      trip: { ...model(), findUniqueOrThrow: jest.fn(async () => TRIP), findUnique: jest.fn(async () => TRIP) },
      mediaRef,
    } as Record<string, unknown>,
    {
      get(target, key: string) {
        if (!(key in target)) target[key] = model();
        return target[key];
      },
    },
  );
  return { prisma, mediaRef };
}

function build(found: unknown[], existingRefs: { id: string }[]) {
  const { prisma, mediaRef } = fakePrisma(existingRefs);
  const client = { searchAssets: jest.fn(async () => found) };
  const connections = {
    getCredentials: jest.fn(async () => ({ serverUrl: 'https://immich', apiKey: 'k' })),
    recordSyncResult: jest.fn(async () => undefined),
  };
  const geotag = { geotagTrip: jest.fn(async () => ({ geotagged: 0, pushed: 0 })) };
  const service = new ImmichSyncService(prisma as never, client as never, connections as never, geotag as never);
  return { service, mediaRef, connections };
}

describe('ImmichSyncService.syncTrip', () => {
  it('removes nothing when Immich suddenly returns no photos at all for a user who has some here', async () => {
    const { service, mediaRef, connections } = build([], [{ id: 'm1' }, { id: 'm2' }]);
    await service.syncTrip('t1');
    expect(mediaRef.deleteMany).not.toHaveBeenCalledWith({ where: { id: { in: ['m1', 'm2'] } } });
    // Said, so the empty answer is visible instead of silently keeping old photos.
    expect(connections.recordSyncResult).toHaveBeenCalledWith('u1', expect.stringContaining('no photos'));
  });

  it('never reads the Immich of somebody who was invited and has not accepted', async () => {
    const { service, connections } = build([], []);
    (TRIP.members as unknown[]).push({ userId: 'invitee', role: TripRole.MEMBER, pending: true });
    try {
      await service.syncTrip('t1');
      expect(connections.getCredentials).not.toHaveBeenCalledWith('invitee');
    } finally {
      TRIP.members.pop();
    }
  });
});

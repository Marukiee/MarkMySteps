import { ForbiddenException, NotFoundException } from '@nestjs/common';
import { MediaService } from './media.service';

const DEAD = {
  id: 'old',
  tripId: 't1',
  userId: 'u1',
  takenAt: new Date('2026-12-16T12:00:00Z'),
  assetType: 'IMAGE',
  caption: 'In de trein naar Eindhoven',
};

function build(options: { dead?: typeof DEAD | null; heir?: string | null; updated?: number } = {}) {
  const prisma = {
    mediaRef: {
      findUnique: jest.fn(async () => options.dead ?? null),
      findFirst: jest.fn(async () => (options.heir ? { id: options.heir } : null)),
      updateMany: jest.fn(async () => ({ count: options.updated ?? 1 })),
      deleteMany: jest.fn(async () => ({ count: 1 })),
    },
    trip: { updateMany: jest.fn(async () => ({ count: 0 })) },
    stop: { updateMany: jest.fn(async () => ({ count: 0 })) },
    $transaction: jest.fn(async (ops: unknown[]) => Promise.all(ops)),
  };
  const trips = { getForEditor: jest.fn(async () => ({ id: 't1' })) };
  const sync = { syncForMissing: jest.fn(async () => undefined) };
  return { service: new MediaService(prisma as never, trips as never, sync as never), prisma, trips, sync };
}

describe('MediaService.setCaption', () => {
  it('keeps the trimmed words with the photo of that trip', async () => {
    const { service, prisma, trips } = build();
    await expect(service.setCaption('t1', 'm1', 'u1', '  Frikandelbroodje!\n')).resolves.toEqual({
      id: 'm1',
      caption: 'Frikandelbroodje!',
    });
    expect(trips.getForEditor).toHaveBeenCalledWith('t1', 'u1');
    expect(prisma.mediaRef.updateMany).toHaveBeenCalledWith({
      where: { id: 'm1', tripId: 't1' },
      data: { caption: 'Frikandelbroodje!' },
    });
  });

  it('takes the story away for an empty text', async () => {
    const { service } = build();
    await expect(service.setCaption('t1', 'm1', 'u1', '   ')).resolves.toEqual({ id: 'm1', caption: null });
  });

  it('refuses a photo of another trip', async () => {
    const { service } = build({ updated: 0 });
    await expect(service.setCaption('t1', 'm9', 'u1', 'x')).rejects.toThrow(NotFoundException);
  });

  it('writes nothing for a guest', async () => {
    const { service, prisma, trips } = build();
    trips.getForEditor.mockRejectedValueOnce(new ForbiddenException());
    await expect(service.setCaption('t1', 'm1', 'guest', 'x')).rejects.toThrow(ForbiddenException);
    expect(prisma.mediaRef.updateMany).not.toHaveBeenCalled();
  });
});

describe('MediaService.forgetMissing', () => {
  it('moves the story to the photo that took its place', async () => {
    const { service, prisma } = build({ dead: DEAD, heir: 'new' });
    await service.forgetMissing('old');
    expect(prisma.mediaRef.updateMany).toHaveBeenCalledWith({
      where: { id: 'new', caption: null },
      data: { caption: DEAD.caption },
    });
    expect(prisma.mediaRef.deleteMany).toHaveBeenCalledWith({ where: { id: 'old' } });
  });

  it('leaves a photo with a story to a sync of its trip while no replacement is known', async () => {
    const { service, prisma, sync } = build({ dead: DEAD, heir: null });
    await service.forgetMissing('old');
    expect(prisma.mediaRef.deleteMany).not.toHaveBeenCalled();
    expect(sync.syncForMissing).toHaveBeenCalledWith('t1');
  });

  it('drops a photo without a story at once', async () => {
    const { service, prisma, sync } = build({ dead: { ...DEAD, caption: '' }, heir: null });
    await service.forgetMissing('old');
    expect(prisma.mediaRef.deleteMany).toHaveBeenCalledWith({ where: { id: 'old' } });
    expect(sync.syncForMissing).not.toHaveBeenCalled();
  });
});

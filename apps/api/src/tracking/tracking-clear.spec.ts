import { TrackingService } from './tracking.service';

function build() {
  const prisma = { locationPoint: { deleteMany: jest.fn(async () => ({ count: 3 })) } };
  const trips = { getForEditor: jest.fn(async () => ({ id: 't1' })) };
  return { service: new TrackingService(prisma as never, trips as never), prisma };
}

describe('TrackingService.clearTracked', () => {
  it('keeps the points put on the map by hand unless asked', async () => {
    const { service, prisma } = build();
    await service.clearTracked('t1', 'u1');
    const where = (prisma.locationPoint.deleteMany.mock.calls[0] as unknown as [{ where: { source: { in: string[] } } }])[0].where;
    expect(where.source.in).not.toContain('MANUAL');
  });

  it('takes them too when the person chooses that', async () => {
    const { service, prisma } = build();
    await service.clearTracked('t1', 'u1', undefined, true);
    const where = (prisma.locationPoint.deleteMany.mock.calls[0] as unknown as [{ where: { source: { in: string[] } } }])[0].where;
    expect(where.source.in).toContain('MANUAL');
  });
});

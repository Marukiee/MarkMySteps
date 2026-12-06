import { TrackingService } from './tracking.service';

function build() {
  const prisma = {
    trip: {
      findUniqueOrThrow: jest.fn(async () => ({
        startDate: new Date('2026-06-01T00:00:00Z'),
        endDate: new Date('2026-06-10T00:00:00Z'),
      })),
    },
    locationPoint: { createMany: jest.fn(async ({ data }: { data: unknown[] }) => ({ count: data.length })) },
  };
  const trips = { assertCanTrack: jest.fn(async () => undefined) };
  return { service: new TrackingService(prisma as never, trips as never), prisma };
}

const point = (recordedAt: string) => ({ clientId: recordedAt, recordedAt, latitude: 34, longitude: -118 });

describe('TrackingService.ingestBatch: the trip on the traveller\'s own days', () => {
  it('keeps the evening of the last day on the US west coast (already the next day in UTC)', async () => {
    const { service } = build();
    // 20:00 on 10 June in Los Angeles.
    const result = await service.ingestBatch('t1', 'u1', [point('2026-06-11T03:00:00.000Z')] as never);
    expect(result.added).toBe(1);
  });

  it('keeps the morning of the first day east of UTC (still the day before in UTC)', async () => {
    const { service } = build();
    // 08:00 on 1 June in Sydney.
    const result = await service.ingestBatch('t1', 'u1', [point('2026-05-31T22:00:00.000Z')] as never);
    expect(result.added).toBe(1);
  });

  it('still drops a point days after the trip', async () => {
    const { service } = build();
    const result = await service.ingestBatch('t1', 'u1', [point('2026-06-13T12:00:00.000Z')] as never);
    expect(result.added).toBe(0);
  });
});

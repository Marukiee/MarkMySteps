import { StopsService } from './stops.service';

function build(existing: { id: string; orderIndex: number; parentStopId: string | null }[]) {
  const tx = {
    stop: {
      findMany: jest.fn(async () => existing),
      create: jest.fn(async () => ({ id: 'new' })),
      update: jest.fn(async () => ({})),
      updateMany: jest.fn(async () => ({ count: 0 })),
    },
  };
  const prisma = { $transaction: jest.fn(async (fn: (t: typeof tx) => Promise<unknown>) => fn(tx)) };
  const trips = { getForEditor: jest.fn(async () => ({ id: 't1' })) };
  const service = new StopsService(prisma as never, trips as never);
  jest.spyOn(service, 'list').mockResolvedValue([]);
  jest.spyOn(service as never, 'syncTripEndDate' as never).mockResolvedValue(undefined as never);
  return { service, tx };
}

describe('StopsService.create', () => {
  it('answers a replayed create (same client id, the first answer was lost) without making it twice', async () => {
    const { service, tx } = build([{ id: 'abc', orderIndex: 0, parentStopId: null }]);
    await expect(
      service.create('t1', 'u1', { id: 'abc', name: 'Oslo', nights: 2, latitude: 59.9, longitude: 10.7 } as never),
    ).resolves.toEqual([]);
    expect(tx.stop.create).not.toHaveBeenCalled();
  });
});

import { NotificationsService } from './notifications.service';

function build(claimed: number) {
  const tx = {
    tripAccessRequest: { updateMany: jest.fn(async () => ({ count: claimed })) },
    tripMember: { createMany: jest.fn(async () => ({ count: 1 })) },
    notification: {
      create: jest.fn(async () => ({})),
      updateMany: jest.fn(async () => ({ count: 1 })),
    },
  };
  const prisma = {
    tripAccessRequest: {
      findUnique: jest.fn(async () => ({
        id: 'req-1',
        tripId: 'trip-1',
        userId: 'guest-1',
        status: 'PENDING',
        trip: { ownerId: 'owner-1' },
      })),
    },
    $transaction: jest.fn(async (fn: (t: typeof tx) => Promise<unknown>) => fn(tx)),
  };
  const service = new NotificationsService(prisma as any);
  return { service, prisma, tx };
}

const status = (promise: Promise<unknown>) =>
  promise.then(
    () => 200,
    (err: { getStatus?: () => number }) => err.getStatus?.() ?? 500,
  );

describe('NotificationsService.decide', () => {
  it('approves and adds the member when this call won the answer', async () => {
    const { service, tx } = build(1);
    await expect(service.decide('req-1', 'owner-1', true)).resolves.toEqual({ status: 'APPROVED' });
    expect(tx.tripAccessRequest.updateMany).toHaveBeenCalledWith(
      expect.objectContaining({ where: { id: 'req-1', status: 'PENDING' } }),
    );
    expect(tx.tripMember.createMany).toHaveBeenCalledTimes(1);
  });

  it('refuses, and adds nobody, when another answer got there between the read and the write', async () => {
    const { service, tx } = build(0);
    expect(await status(service.decide('req-1', 'owner-1', true))).toBe(400);
    expect(tx.tripMember.createMany).not.toHaveBeenCalled();
    expect(tx.notification.create).not.toHaveBeenCalled();
  });
});

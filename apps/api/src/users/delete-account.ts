import type { PrismaService } from '../prisma/prisma.service';

/**
 * An account and everything that is only theirs, gone for good: by an admin, or by the person themselves from the
 * bottom of their account page (Mark; Apple wants it in the app). A trip they own that others travelled on goes to
 * the companion who has been on it longest, instead of disappearing with everybody's notes, comments, photos and
 * routes on it. A trip with nobody else (or only guests) goes with them. The rest cascades: their trips, their
 * places on other trips, points, media references, connections, sessions and notifications.
 */
export async function deleteAccount(prisma: PrismaService, userId: string): Promise<void> {
  await prisma.$transaction(async (tx) => {
    const owned = await tx.trip.findMany({
      where: { ownerId: userId },
      select: {
        id: true,
        members: {
          where: { userId: { not: userId }, role: { not: 'GUEST' }, pending: false },
          orderBy: { joinedAt: 'asc' },
          take: 1,
          select: { userId: true },
        },
      },
    });
    for (const trip of owned) {
      const heir = trip.members[0];
      if (!heir) continue;
      await tx.trip.update({ where: { id: trip.id }, data: { ownerId: heir.userId } });
      await tx.tripMember.update({
        where: { tripId_userId: { tripId: trip.id, userId: heir.userId } },
        data: { role: 'OWNER' },
      });
    }
    await tx.user.delete({ where: { id: userId } });
  });
}

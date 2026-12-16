import { Injectable, NotFoundException } from '@nestjs/common';
import { MediaRef } from '@prisma/client';
import { ImmichSyncService } from '../immich/immich-sync.service';
import { PrismaService } from '../prisma/prisma.service';
import { TripsService } from '../trips/trips.service';
import { coverSuccessor, passCaptionOn } from './cover-succession';

export type MediaItem = Pick<
  MediaRef,
  | 'id'
  | 'userId'
  | 'immichAssetId'
  | 'assetType'
  | 'takenAt'
  | 'takenAtLocal'
  | 'latitude'
  | 'longitude'
  | 'width'
  | 'height'
  | 'caption'
>;

@Injectable()
export class MediaService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly trips: TripsService,
    private readonly sync: ImmichSyncService,
  ) {}

  /**
   * Lists a trip's media, ordered by capture time.
   * `userIds` narrows to specific travellers (map person-filter).
   */
  async listForTrip(tripId: string, requesterId: string, userIds?: string[]): Promise<MediaItem[]> {
    await this.trips.getForMember(tripId, requesterId); // membership check

    return this.prisma.mediaRef.findMany({
      where: {
        tripId,
        ...(userIds && userIds.length > 0 ? { userId: { in: userIds } } : {}),
      },
      orderBy: { takenAt: 'asc' },
      select: {
        id: true,
        userId: true,
        immichAssetId: true,
        assetType: true,
        takenAt: true,
        takenAtLocal: true,
        latitude: true,
        longitude: true,
        width: true,
        height: true,
        caption: true,
      },
    });
  }

  /**
   * Writes (or with an empty text takes away) the story with one photo.
   *
   * One text per photo, whoever wrote it: the people who were there tell it
   * together. Guests and everybody who only follows the trip read along.
   */
  async setCaption(
    tripId: string,
    mediaRefId: string,
    requesterId: string,
    text: string,
  ): Promise<{ id: string; caption: string | null }> {
    await this.trips.getForEditor(tripId, requesterId);
    const caption = text.trim() || null;
    const { count } = await this.prisma.mediaRef.updateMany({
      where: { id: mediaRefId, tripId },
      data: { caption },
    });
    if (count === 0) throw new NotFoundException('Media not found');
    return { id: mediaRefId, caption };
  }

  /** Returns the MediaRef if the requester shares the trip; 404 otherwise. */
  /**
   * Drops a reference to a photo Immich no longer has, and anything pointing
   * at it.
   *
   * A cover is stored as a plain media id rather than a relation, so a photo
   * deleted in Immich left the trip (or the stop) fronted by a picture nobody
   * can fetch: a white rectangle that never finished loading, and no way back
   * to a working cover short of picking a new one by hand. The next sync would
   * drop the reference anyway; this does it the moment the gap is discovered,
   * so the cover moves on to the replacement photo, or failing that falls back
   * to the trip's own first photo, straight away.
   */
  async forgetMissing(mediaRefId: string): Promise<void> {
    const dead = await this.prisma.mediaRef.findUnique({ where: { id: mediaRefId } });
    if (!dead) return;
    // A photo that was re-edited and re-added is the same photograph under a
    // new id, and a cover that pointed at the old one follows it there.
    const heir = await coverSuccessor(this.prisma, dead);
    // Somebody wrote a story with it and no replacement is known yet: a sync
    // brings that in and moves the words over, or drops the photo when there is
    // none. Asked for right away, since an old trip is not synced by itself and
    // would keep showing a hole.
    if (dead.caption && !heir) {
      void this.sync.syncForMissing(dead.tripId);
      return;
    }
    await passCaptionOn(this.prisma, dead, heir);
    await this.prisma.$transaction([
      this.prisma.trip.updateMany({
        where: { coverMediaId: mediaRefId },
        data: { coverMediaId: heir },
      }),
      this.prisma.stop.updateMany({
        where: { coverMediaId: mediaRefId },
        data: { coverMediaId: heir },
      }),
      this.prisma.mediaRef.deleteMany({ where: { id: mediaRefId } }),
    ]);
  }

  async getForRequester(mediaRefId: string, requesterId: string): Promise<MediaRef> {
    const media = await this.prisma.mediaRef.findFirst({
      where: {
        id: mediaRefId,
        trip: { members: { some: { userId: requesterId } } },
      },
    });
    if (!media) {
      throw new NotFoundException('Media not found');
    }
    return media;
  }
}

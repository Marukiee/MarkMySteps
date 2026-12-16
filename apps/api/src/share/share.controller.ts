import {
  Body,
  Controller,
  Delete,
  Get,
  Patch,
  Put,
  Headers,
  HttpCode,
  HttpStatus,
  NotFoundException,
  Param,
  ParseUUIDPipe,
  Post,
  Query,
  Res,
  UnauthorizedException,
  UseGuards,
} from '@nestjs/common';
import { Throttle } from '@nestjs/throttler';
import type { Response as ExpressResponse } from 'express';
import { IsOptional, IsString, Length, MaxLength, ValidateIf } from 'class-validator';
import type { JwtPayload } from '../auth/auth.service';
import { CurrentUser } from '../auth/decorators/current-user.decorator';
import { PublicCommentDto } from '../comments/comments.controller';
import { CommentsService, PublicPhotoComment } from '../comments/comments.service';
import { SetReactionDto } from '../reactions/reactions.controller';
import { ReactionsService, ReactionsView } from '../reactions/reactions.service';
import { JwtAuthGuard } from '../auth/guards/jwt-auth.guard';
import { ImmichClientService } from '../immich/immich-client.service';
import { ImmichConnectionService } from '../immich/immich-connection.service';
import { PrismaService } from '../prisma/prisma.service';
import { PlannedStop, StopsService } from '../stops/stops.service';
import { RouteCollection, TrackingService } from '../tracking/tracking.service';
import { countStopPlaces, TripsService } from '../trips/trips.service';
import { ShareLinkInfo, ShareService, ShareTokenPayload } from './share.service';
import { abortWhenClosed, pipeUpstream } from '../common/pipe-upstream';

class CreateShareDto {
  @IsOptional()
  @IsString()
  @Length(4, 128)
  password?: string;
}

/**
 * `password: null` clears it, a string sets it. Absent means "leave it
 * alone", which is why null has to be spelled out rather than inferred from
 * an empty body.
 */
class UpdateShareDto {
  @IsOptional()
  @ValidateIf((_, value) => value !== null)
  @IsString()
  @Length(4, 128)
  password?: string | null;
}

class UnlockShareDto {
  @IsOptional()
  @IsString()
  @MaxLength(128)
  password?: string;
}

/** Owner-side management of a trip's share links. */
@Controller('trips/:tripId/share')
@UseGuards(JwtAuthGuard)
export class ShareManagementController {
  constructor(private readonly share: ShareService) {}

  @Post()
  @Throttle({ default: { ttl: 60_000, limit: 10 } })
  create(
    @CurrentUser() user: JwtPayload,
    @Param('tripId', ParseUUIDPipe) tripId: string,
    @Body() dto: CreateShareDto,
  ): Promise<ShareLinkInfo> {
    return this.share.create(tripId, user.sub, dto.password);
  }

  @Get()
  list(
    @CurrentUser() user: JwtPayload,
    @Param('tripId', ParseUUIDPipe) tripId: string,
  ): Promise<ShareLinkInfo[]> {
    return this.share.list(tripId, user.sub);
  }

  /**
   * Reads one link's password back. Rate-limited hard: this is the one
   * endpoint that hands a secret to somebody who is already allowed to have
   * it, and there is no reason to ask for it more than a few times a minute.
   */
  @Get(':linkId/password')
  @Throttle({ default: { ttl: 60_000, limit: 10 } })
  reveal(
    @CurrentUser() user: JwtPayload,
    @Param('tripId', ParseUUIDPipe) tripId: string,
    @Param('linkId', ParseUUIDPipe) linkId: string,
  ): Promise<{ password: string | null; recoverable: boolean }> {
    return this.share.revealPassword(tripId, user.sub, linkId);
  }

  @Patch(':linkId')
  setPassword(
    @CurrentUser() user: JwtPayload,
    @Param('tripId', ParseUUIDPipe) tripId: string,
    @Param('linkId', ParseUUIDPipe) linkId: string,
    @Body() dto: UpdateShareDto,
  ): Promise<ShareLinkInfo> {
    return this.share.setPassword(tripId, user.sub, linkId, dto.password ?? null);
  }

  @Delete(':linkId')
  @HttpCode(HttpStatus.NO_CONTENT)
  async remove(
    @CurrentUser() user: JwtPayload,
    @Param('tripId', ParseUUIDPipe) tripId: string,
    @Param('linkId', ParseUUIDPipe) linkId: string,
  ): Promise<void> {
    await this.share.remove(tripId, user.sub, linkId);
  }
}

/**
 * Public, unauthenticated share endpoints. A session token (obtained via
 * the unlock endpoint, password-checked when set) scopes every data
 * request to exactly one trip, read-only.
 */
@Controller('share')
@Throttle({ default: { ttl: 60_000, limit: 60 } })
export class SharePublicController {
  constructor(
    private readonly share: ShareService,
    private readonly tracking: TrackingService,
    private readonly stops: StopsService,
    private readonly trips: TripsService,
    private readonly prisma: PrismaService,
    private readonly connections: ImmichConnectionService,
    private readonly immich: ImmichClientService,
    private readonly comments: CommentsService,
    private readonly reactions: ReactionsService,
  ) {}

  @Get(':slug/info')
  info(@Param('slug') slug: string): Promise<{ title: string; hasPassword: boolean; server: string | null }> {
    return this.share.publicInfo(slug);
  }

  @Post(':slug/session')
  @Throttle({ default: { ttl: 60_000, limit: 10 } })
  unlock(@Param('slug') slug: string, @Body() dto: UnlockShareDto): Promise<{ token: string; server: string | null }> {
    return this.share.createSession(slug, dto.password);
  }

  @Get(':slug/trip')
  async trip(@Param('slug') slug: string, @Headers('x-share-token') token: string) {
    const session = await this.requireSession(slug, token);
    const trip = await this.prisma.trip.findUniqueOrThrow({
      where: { id: session.tripId },
      select: {
        title: true,
        description: true,
        startDate: true,
        endDate: true,
        coverMediaId: true,
        // The trip's own colour: the page wears it when the cover is nearly grey, as the app does.
        color: true,
        // The role, so the page counts companions and not the guests.
        // Somebody invited who has not said yes is not on the trip yet, not even as a face here.
        members: {
          where: { pending: false },
          select: { userId: true, role: true, user: { select: { displayName: true } } },
        },
        // Fallback cover: the first photo of the trip.
        mediaRefs: { take: 1, orderBy: { takenAt: 'asc' }, select: { id: true } },
      },
    });
    const { mediaRefs, coverMediaId, ...rest } = trip;
    // The public page shows the same header card as the app: cover, dates and
    // the trip's numbers.
    const [stats, planned] = await Promise.all([
      this.trips.getStatsUnchecked(session.tripId),
      this.prisma.stop.findMany({
        where: { tripId: session.tripId, latitude: { not: null } },
        select: { name: true, latitude: true, longitude: true, parentStopId: true },
      }),
    ]);
    // A cover is a plain media id, not a relation: a photo deleted in Immich
    // leaves the trip pointing at one nobody can fetch, and the header card
    // came up blank. Gone means never chosen, so the first photo stands in.
    const coverAlive =
      coverMediaId !== null &&
      (await this.prisma.mediaRef.count({
        where: { id: coverMediaId, tripId: session.tripId },
      })) > 0;
    return {
      ...rest,
      resolvedCoverId: (coverAlive ? coverMediaId : null) ?? mediaRefs[0]?.id ?? null,
      stats: { ...stats, stops: countStopPlaces(planned) },
    };
  }

  /**
   * The route, as one line: the trip owner's.
   *
   * A trip is often travelled together, and every companion's tracker draws a
   * line of its own. Side by side on a public page that reads as several
   * different routes between the same two towns, which is not what the trip
   * looked like. The people at home get the owner's track; the app still shows
   * everybody's, with the names to tell them apart.
   */
  @Get(':slug/route')
  async route(
    @Param('slug') slug: string,
    @Headers('x-share-token') token: string,
  ): Promise<RouteCollection> {
    const session = await this.requireSession(slug, token);
    const trip = await this.prisma.trip.findUniqueOrThrow({
      where: { id: session.tripId },
      select: { ownerId: true },
    });
    return this.tracking.getRoutesUnchecked(session.tripId, { userIds: [trip.ownerId] });
  }

  @Get(':slug/stops')
  async shareStops(
    @Param('slug') slug: string,
    @Headers('x-share-token') token: string,
  ): Promise<Omit<PlannedStop, 'notes'>[]> {
    const session = await this.requireSession(slug, token);
    // The planning notes (booking codes, addresses) are the travellers' own, not
    // for everyone with the link. The day stories are what the link shares.
    return (await this.stops.listUnchecked(session.tripId)).map(({ notes: _notes, ...stop }) => stop);
  }

  /**
   * The day stories, read-only. Scoped to the trip the session was issued
   * for, never to anything in the request. Only the words and the author's
   * display name go out: no author id, no e-mail, nothing else about the
   * account behind them.
   */
  @Get(':slug/notes')
  async notes(@Param('slug') slug: string, @Headers('x-share-token') token: string) {
    const session = await this.requireSession(slug, token);
    const notes = await this.prisma.tripNote.findMany({
      where: { tripId: session.tripId },
      orderBy: [{ day: 'asc' }, { createdAt: 'asc' }],
      select: { id: true, day: true, body: true, author: { select: { displayName: true } } },
    });
    return notes.map((n) => ({
      id: n.id,
      day: n.day.toISOString().slice(0, 10),
      body: n.body,
      authorName: n.author.displayName,
    }));
  }

  /**
   * How many photos there are and when the newest was taken: what an app that follows this trip asks in the
   * background to know whether there is anything new, without fetching the whole list every time.
   */
  @Get(':slug/latest')
  async latest(@Param('slug') slug: string, @Headers('x-share-token') token: string) {
    const session = await this.requireSession(slug, token);
    const [count, newest] = await Promise.all([
      this.prisma.mediaRef.count({ where: { tripId: session.tripId } }),
      this.prisma.mediaRef.findFirst({
        where: { tripId: session.tripId },
        orderBy: { takenAt: 'desc' },
        select: { takenAt: true },
      }),
    ]);
    return { count, latestTakenAt: newest?.takenAt ?? null };
  }

  @Get(':slug/media')
  async media(@Param('slug') slug: string, @Headers('x-share-token') token: string) {
    const session = await this.requireSession(slug, token);
    return this.prisma.mediaRef.findMany({
      where: { tripId: session.tripId },
      orderBy: { takenAt: 'asc' },
      select: {
        id: true,
        userId: true,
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
   * Thumbnails also accept the session token as a `?t=` query parameter. That
   * lets the public page use plain <img src> tags, so the browser handles lazy
   * loading, decoding and its own HTTP cache — fetching every photo as a blob
   * instead is what made the shared trip crawl on a phone.
   *
   * The grid gets Immich's small rendition by default; only the viewer asks
   * for `?size=preview`. Serving the ~1440px preview into a grid meant a page
   * of two hundred photos pulled tens of megabytes it never showed.
   */
  @Get(':slug/media/:id/thumbnail')
  @Throttle({ default: { ttl: 60_000, limit: 1200 } })
  async thumbnail(
    @Param('slug') slug: string,
    @Param('id', ParseUUIDPipe) id: string,
    @Headers('x-share-token') token: string,
    @Query('t') queryToken: string | undefined,
    @Query('size') size: string | undefined,
    @Res() res: ExpressResponse,
  ): Promise<void> {
    const session = await this.requireSession(slug, token || queryToken);
    const media = await this.prisma.mediaRef.findFirst({
      where: { id, tripId: session.tripId },
    });
    if (!media) throw new NotFoundException('Media not found');

    const credentials = await this.connections.getCredentials(media.userId);
    if (!credentials) throw new NotFoundException('Media unavailable');

    // `?size=original` is what the viewer's download action asks for: the file
    // as it was uploaded. A share link already shows every photo in this trip,
    // so being able to keep one is not a wider door than the page itself.
    const upstream =
      size === 'original'
        ? await this.immich.fetchOriginal(
            credentials.serverUrl,
            credentials.apiKey,
            media.immichAssetId,
            abortWhenClosed(res),
          )
        : await this.immich.fetchThumbnail(
            credentials.serverUrl,
            credentials.apiKey,
            media.immichAssetId,
            size === 'preview' ? 'preview' : 'thumbnail',
            abortWhenClosed(res),
          );
    res.setHeader('Content-Type', upstream.headers.get('content-type') ?? 'image/jpeg');
    const disposition = upstream.headers.get('content-disposition');
    if (disposition) res.setHeader('Content-Disposition', disposition);
    const length = upstream.headers.get('content-length');
    if (length) res.setHeader('Content-Length', length);
    // A media id always resolves to the same picture, so the browser can keep
    // it without revalidating — scrolling back up costs nothing.
    res.setHeader('Cache-Control', 'private, max-age=86400, immutable');
    // Through pipeline: a stream that breaks off halfway must not take the
    // whole server down with it.
    await pipeUpstream(upstream, res);
  }

  /**
   * Video playback for a shared trip, with Range passed through so the
   * scrubber works. Same authorization as the thumbnails: the link's own
   * session token, in the query, because a <video> element cannot send
   * headers. Without this a shared video was a still frame you could not play.
   */
  @Get(':slug/media/:id/video')
  @Throttle({ default: { ttl: 60_000, limit: 240 } })
  async video(
    @Param('slug') slug: string,
    @Param('id', ParseUUIDPipe) id: string,
    @Headers('x-share-token') token: string,
    @Query('t') queryToken: string | undefined,
    @Headers('range') range: string | undefined,
    @Res() res: ExpressResponse,
  ): Promise<void> {
    const session = await this.requireSession(slug, token || queryToken);
    const media = await this.prisma.mediaRef.findFirst({
      where: { id, tripId: session.tripId },
    });
    if (!media) throw new NotFoundException('Media not found');

    const credentials = await this.connections.getCredentials(media.userId);
    if (!credentials) throw new NotFoundException('Media unavailable');

    const upstream = await this.immich.fetchVideo(
      credentials.serverUrl,
      credentials.apiKey,
      media.immichAssetId,
      range,
      abortWhenClosed(res),
    );

    res.status(upstream.status);
    for (const header of ['content-type', 'content-length', 'content-range', 'accept-ranges']) {
      const value = upstream.headers.get(header);
      if (value) res.setHeader(header, value);
    }
    res.setHeader('Cache-Control', 'private, no-store');
    // Through pipeline: a stream that breaks off halfway must not take the
    // whole server down with it.
    await pipeUpstream(upstream, res);
  }

  /**
   * Every comment on the trip's photos and stories, in one go: the page needs
   * them all to flag the photos that have some, and a trip's worth is a few
   * dozen lines.
   */
  @Get(':slug/comments')
  async listComments(
    @Param('slug') slug: string,
    @Headers('x-share-token') token: string,
  ): Promise<PublicPhotoComment[]> {
    const session = await this.requireSession(slug, token);
    return this.comments.listPublic(session.tripId);
  }

  /**
   * A visitor's comment. No account behind it, only the name they typed, so
   * it is held to a handful a minute; the trip owner can take any of them
   * away again from the app.
   */
  @Post(':slug/media/:id/comments')
  @Throttle({ default: { ttl: 60_000, limit: 6 } })
  async addComment(
    @Param('slug') slug: string,
    @Param('id', ParseUUIDPipe) id: string,
    @Headers('x-share-token') token: string,
    @Body() dto: PublicCommentDto,
  ): Promise<PublicPhotoComment> {
    const session = await this.requireSession(slug, token);
    return this.comments.addPublic(session.tripId, { mediaId: id }, dto.name, dto.body);
  }

  /** A visitor's comment on a day's story. Same rules as on a photo. */
  @Post(':slug/days/:day/comments')
  @Throttle({ default: { ttl: 60_000, limit: 6 } })
  async addDayComment(
    @Param('slug') slug: string,
    @Param('day') day: string,
    @Headers('x-share-token') token: string,
    @Body() dto: PublicCommentDto,
  ): Promise<PublicPhotoComment> {
    const session = await this.requireSession(slug, token);
    return this.comments.addPublic(session.tripId, { day }, dto.name, dto.body);
  }

  /**
   * The likes on the trip's photos and comments, and which ones this browser
   * gave. The browser's own random key (x-reactor) is who a visitor is here:
   * no account needed to like a photo.
   */
  @Get(':slug/reactions')
  async listReactions(
    @Param('slug') slug: string,
    @Headers('x-share-token') token: string,
    @Headers('x-reactor') reactor: string | undefined,
  ): Promise<ReactionsView> {
    const session = await this.requireSession(slug, token);
    return this.reactions.listPublic(session.tripId, reactor);
  }

  @Put(':slug/media/:id/reaction')
  @HttpCode(HttpStatus.NO_CONTENT)
  @Throttle({ default: { ttl: 60_000, limit: 60 } })
  async setReaction(
    @Param('slug') slug: string,
    @Param('id', ParseUUIDPipe) id: string,
    @Headers('x-share-token') token: string,
    @Headers('x-reactor') reactor: string | undefined,
    @Body() dto: SetReactionDto,
  ): Promise<void> {
    const session = await this.requireSession(slug, token);
    if (!reactor) throw new UnauthorizedException('Missing reactor key');
    await this.reactions.setPublic(session.tripId, { mediaId: id }, reactor, dto.kind ?? null, visitorName(dto.name));
  }

  /** The same on a comment. */
  @Put(':slug/comments/:id/reaction')
  @HttpCode(HttpStatus.NO_CONTENT)
  @Throttle({ default: { ttl: 60_000, limit: 60 } })
  async setCommentReaction(
    @Param('slug') slug: string,
    @Param('id', ParseUUIDPipe) id: string,
    @Headers('x-share-token') token: string,
    @Headers('x-reactor') reactor: string | undefined,
    @Body() dto: SetReactionDto,
  ): Promise<void> {
    const session = await this.requireSession(slug, token);
    if (!reactor) throw new UnauthorizedException('Missing reactor key');
    await this.reactions.setPublic(session.tripId, { commentId: id }, reactor, dto.kind ?? null, visitorName(dto.name));
  }

  private async requireSession(slug: string, token?: string): Promise<ShareTokenPayload> {
    if (!token) throw new UnauthorizedException('Missing share token');
    const session = await this.share.verifyToken(token);
    if (session.slug !== slug) throw new UnauthorizedException('Invalid share token');
    return session;
  }
}

/** A visitor's name as given, tidied: trimmed, inner runs of space made one, nothing when empty. */
function visitorName(name: string | null | undefined): string | null {
  const clean = (name ?? '').replace(/\s+/g, ' ').trim().slice(0, 60);
  return clean || null;
}

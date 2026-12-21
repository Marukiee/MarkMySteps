import {
  ForbiddenException,
  Injectable,
  NotFoundException,
  UnauthorizedException,
} from '@nestjs/common';
import { JwtService } from '@nestjs/jwt';
import * as argon2 from 'argon2';
import { createHash, randomBytes } from 'node:crypto';
import { TripRole } from '@prisma/client';
import { LoginAttemptsService, PASSWORD_ATTEMPTS } from '../auth/login-attempts.service';
import { tooManyAttempts } from '../auth/two-factor.service';
import { CryptoService } from '../common/crypto/crypto.service';
import { PrismaService } from '../prisma/prisma.service';
import { TripsService } from '../trips/trips.service';

export interface ShareLinkInfo {
  id: string;
  slug: string;
  /** The link: a path the app puts its own server address in front of, or a whole address when SHARE_URL is set. */
  url: string;
  hasPassword: boolean;
  /**
   * Whether this caller may change the link itself. Travel companions see the
   * links their trip's owner made and can pass them on, but making, revoking
   * and re-passwording one stays with the owner.
   */
  canManage: boolean;
  createdAt: Date;
}

/** Payload of a share session token — read-only access to one trip. */
export interface ShareTokenPayload {
  scope: 'share';
  slug: string;
  tripId: string;
  /**
   * Fingerprint of the link's password when the token was made. A new or
   * removed password changes it, which ends every session opened under the old
   * one. Absent on a link without a password.
   */
  pv?: string;
}

const SLUG_BYTES = 12; // 16 base64url chars — unguessable
const SHARE_TOKEN_TTL = '7d';

@Injectable()
export class ShareService {
  // Wrong passwords per link, whoever sends them. The per-address limit does
  // nothing against many addresses and one link; same idea as the sign-in lock.
  private readonly attempts = new LoginAttemptsService();

  constructor(
    private readonly prisma: PrismaService,
    private readonly trips: TripsService,
    private readonly jwt: JwtService,
    private readonly crypto: CryptoService,
  ) {}

  // ---- Management (trip owner) + reading (travel companions) ----

  async create(tripId: string, userId: string, password?: string): Promise<ShareLinkInfo> {
    const trip = await this.trips.getForMember(tripId, userId);
    if (trip.ownerId !== userId) {
      throw new ForbiddenException('Only the trip owner can create share links');
    }

    const link = await this.prisma.shareLink.create({
      data: {
        tripId,
        slug: randomBytes(SLUG_BYTES).toString('base64url'),
        ...(await this.passwordFields(password ?? null)),
      },
    });
    return toInfo(link, true);
  }

  /**
   * The trip's links, for everybody travelling on it.
   *
   * A companion is on the same trip; when the owner has made a link to send
   * home, they should be able to send it too, rather than asking for it back.
   * A guest was invited to look at this trip and is given nothing to hand on.
   */
  async list(tripId: string, userId: string): Promise<ShareLinkInfo[]> {
    const trip = await this.trips.getForMember(tripId, userId);
    const role = roleOf(trip, userId);
    if (role === TripRole.GUEST) return [];
    const links = await this.prisma.shareLink.findMany({
      where: { tripId },
      orderBy: { createdAt: 'desc' },
    });
    return links.map((link) => toInfo(link, trip.ownerId === userId));
  }

  /**
   * Hands back the password of one link, for the people already on the trip.
   *
   * `password: null` with `recoverable: false` is a link from before passwords
   * were kept recoverable: only its hash exists, so nobody can read it back
   * and the honest answer is to set a new one.
   */
  async revealPassword(
    tripId: string,
    userId: string,
    linkId: string,
  ): Promise<{ password: string | null; recoverable: boolean }> {
    const trip = await this.trips.getForMember(tripId, userId);
    if (roleOf(trip, userId) === TripRole.GUEST) {
      throw new ForbiddenException('Guests cannot see share passwords');
    }
    const link = await this.prisma.shareLink.findFirst({ where: { id: linkId, tripId } });
    if (!link) throw new NotFoundException('Share link not found');
    if (!link.passwordHash) return { password: null, recoverable: true };
    if (!link.passwordEnc) return { password: null, recoverable: false };
    return { password: this.crypto.decrypt(link.passwordEnc), recoverable: true };
  }

  /**
   * Sets or clears a link's password without changing its slug.
   *
   * Rotating the link is the destructive option: everyone who already has it
   * loses access. Deciding afterwards that the link should be protected (or no
   * longer needs to be) is the common case, and it should not cost the URL you
   * already sent round.
   */
  async setPassword(
    tripId: string,
    userId: string,
    linkId: string,
    password: string | null,
  ): Promise<ShareLinkInfo> {
    const trip = await this.trips.getForMember(tripId, userId);
    if (trip.ownerId !== userId) {
      throw new ForbiddenException('Only the trip owner can change share links');
    }
    const link = await this.prisma.shareLink.findFirst({ where: { id: linkId, tripId } });
    if (!link) throw new NotFoundException('Share link not found');

    const updated = await this.prisma.shareLink.update({
      where: { id: link.id },
      data: await this.passwordFields(password),
    });
    return toInfo(updated, true);
  }

  async remove(tripId: string, userId: string, linkId: string): Promise<void> {
    const trip = await this.trips.getForMember(tripId, userId);
    if (trip.ownerId !== userId) {
      throw new ForbiddenException('Only the trip owner can remove share links');
    }
    await this.prisma.shareLink.deleteMany({ where: { id: linkId, tripId } });
  }

  // ---- Public access ----

  /**
   * Basic info shown before unlocking: trip title + whether a password is needed, and the server's own lasting
   * address (see serverUrl) for an app that follows the trip.
   */
  async publicInfo(slug: string): Promise<{ title: string; hasPassword: boolean; server: string | null }> {
    const link = await this.findBySlug(slug);
    return { title: link.trip.title, hasPassword: link.passwordHash !== null, server: serverUrl() };
  }

  /** Exchanges slug (+ password when set) for a read-only session token, with the server's lasting address. */
  async createSession(slug: string, password?: string): Promise<{ token: string; server: string | null }> {
    const link = await this.findBySlug(slug);

    if (link.passwordHash) {
      // Checked before the password, so a right guess after the lock is no
      // way to find out that it was right.
      const locked = this.attempts.lockedForMs(attemptKey(slug));
      if (locked > 0) throw tooManyAttempts(locked);
      // Only a new guess counts. An app that follows the trip keeps the password it
      // was given; when the owner changed it, one phone sent the old one with every
      // photo and locked the link for everybody else within a second.
      const guess = password ? guessFingerprint(link.passwordHash, password) : null;
      if (!password || !guess || this.attempts.missedBefore(attemptKey(slug), PASSWORD_ATTEMPTS, guess)) {
        throw new UnauthorizedException('Wrong password');
      }
      const valid = await argon2.verify(link.passwordHash, password).catch(() => false);
      if (!valid) {
        this.attempts.recordFailure(attemptKey(slug), PASSWORD_ATTEMPTS, guess);
        throw new UnauthorizedException('Wrong password');
      }
      this.attempts.recordSuccess(attemptKey(slug));
    }

    const payload: ShareTokenPayload = { scope: 'share', slug, tripId: link.tripId };
    if (link.passwordHash) payload.pv = passwordFingerprint(link.passwordHash);
    return { token: await this.jwt.signAsync(payload, { expiresIn: SHARE_TOKEN_TTL }), server: serverUrl() };
  }

  /** Validates a share token and confirms the link still exists. */
  async verifyToken(token: string): Promise<ShareTokenPayload> {
    let payload: ShareTokenPayload;
    try {
      payload = await this.jwt.verifyAsync<ShareTokenPayload>(token);
    } catch {
      throw new UnauthorizedException('Invalid share token');
    }
    if (payload.scope !== 'share') {
      throw new UnauthorizedException('Invalid share token');
    }
    // Revoking the link kills existing sessions too.
    const link = await this.prisma.shareLink.findUnique({ where: { slug: payload.slug } });
    if (!link || link.tripId !== payload.tripId) {
      throw new UnauthorizedException('This share link has been revoked');
    }
    // A session opened under an old password does not survive a new one, or
    // the removal of it: changing the password is how an owner locks out
    // somebody who had it. Compared as "" when the link has no password.
    const expected = link.passwordHash ? passwordFingerprint(link.passwordHash) : '';
    if ((payload.pv ?? '') !== expected) {
      throw new UnauthorizedException('Invalid share token');
    }
    return payload;
  }

  /** Hash to check against, ciphertext to read back. Both cleared together. */
  private async passwordFields(
    password: string | null,
  ): Promise<{ passwordHash: string | null; passwordEnc: string | null }> {
    if (!password) return { passwordHash: null, passwordEnc: null };
    return {
      passwordHash: await argon2.hash(password, { type: argon2.argon2id }),
      passwordEnc: this.crypto.encrypt(password),
    };
  }

  private async findBySlug(slug: string) {
    const link = await this.prisma.shareLink.findUnique({
      where: { slug },
      include: { trip: { select: { title: true } } },
    });
    if (!link) {
      throw new NotFoundException('Share link not found');
    }
    return link;
  }
}

function attemptKey(slug: string): string {
  return `share:${slug}`;
}

/** Short and one-way: enough to tell one password from the next. */
function passwordFingerprint(passwordHash: string): string {
  return createHash('sha256').update(passwordHash).digest('hex').slice(0, 16);
}

/** One guess at one password: another guess, or the same one after the password changed, gives another. Kept in memory only. */
function guessFingerprint(passwordHash: string, password: string): string {
  return createHash('sha256').update(`${passwordHash}\n${password}`).digest('hex');
}

/**
 * Where new share links point (SHARE_URL), for example a short domain of their own. Unset: the address the app or
 * the website itself uses. Links made before keep working, on every address that reaches this server.
 */
export function shareUrl(): string | null {
  return cleanOrigin(process.env.SHARE_URL);
}

/**
 * This server's own lasting address (SERVER_URL). An app that follows a trip through a share link keeps talking to
 * this one, so the following goes on when the domain of the link itself goes (Mark: a domain not paid for any more).
 * Unset: the app keeps the address of the link.
 */
export function serverUrl(): string | null {
  return cleanOrigin(process.env.SERVER_URL);
}

/** An address as https://host (or http, with a port), without a path or a slash at the end; null for anything else. */
export function cleanOrigin(value: string | undefined): string | null {
  const v = value?.trim().replace(/\/+$/, '');
  return v && /^https?:\/\/[a-z0-9.-]+(:\d+)?$/i.test(v) ? v.toLowerCase() : null;
}

function toInfo(
  link: {
    id: string;
    slug: string;
    passwordHash: string | null;
    createdAt: Date;
  },
  canManage: boolean,
): ShareLinkInfo {
  return {
    id: link.id,
    slug: link.slug,
    url: `${shareUrl() ?? ''}/s/${link.slug}`,
    hasPassword: link.passwordHash !== null,
    canManage,
    createdAt: link.createdAt,
  };
}

function roleOf(
  trip: { ownerId: string; members: { userId: string; role: TripRole }[] },
  userId: string,
): TripRole {
  if (trip.ownerId === userId) return TripRole.OWNER;
  return trip.members.find((m) => m.userId === userId)?.role ?? TripRole.GUEST;
}

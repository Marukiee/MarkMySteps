import {
  CanActivate,
  ExecutionContext,
  ForbiddenException,
  Injectable,
  UnauthorizedException,
} from '@nestjs/common';
import { Reflector } from '@nestjs/core';
import { JwtService } from '@nestjs/jwt';
import { AccountStatus } from '@prisma/client';
import type { Request } from 'express';
import { PrismaService } from '../../prisma/prisma.service';
import type { JwtPayload } from '../auth.service';
import { ALLOW_PENDING } from '../decorators/allow-pending.decorator';

export interface AuthenticatedRequest extends Request {
  user: JwtPayload;
}

/** How long an account's status is trusted before the database is asked again. */
const STATUS_TTL_MS = 30_000;
const MAX_CACHED = 5_000;

@Injectable()
export class JwtAuthGuard implements CanActivate {
  // Per user id, in memory. A rejection or a deletion takes effect within
  // half a minute instead of when the access token happens to expire, and a
  // busy app does not add a query to every request.
  private readonly statuses = new Map<string, { status: AccountStatus | null; at: number }>();

  constructor(
    private readonly jwt: JwtService,
    private readonly reflector: Reflector,
    private readonly prisma: PrismaService,
  ) {}

  async canActivate(context: ExecutionContext): Promise<boolean> {
    const request = context.switchToHttp().getRequest<AuthenticatedRequest>();
    const token = extractBearerToken(request);
    if (!token) {
      throw new UnauthorizedException('Missing access token');
    }

    let payload: JwtPayload;
    try {
      payload = await this.jwt.verifyAsync<JwtPayload>(token);
    } catch {
      throw new UnauthorizedException('Invalid or expired access token');
    }

    // Signed by us is not the same as "is an access token".
    //
    // The share links and the video proxy mint their own tokens with the same
    // key, and those carry a scope instead of a subject. Handed in here they
    // verified perfectly well and left `user.sub` undefined — and `undefined`
    // in a Prisma filter is not "matches nobody", it is "no filter at all", so
    // every membership check below would have waved them through to every trip
    // on the server. A share link is given to people outside; this is the line
    // that keeps it a share link.
    if (typeof payload.sub !== 'string' || payload.sub.length === 0) {
      throw new UnauthorizedException('Invalid access token');
    }
    if ('scope' in payload) {
      throw new UnauthorizedException('Invalid access token');
    }
    request.user = payload;

    const allowed = this.reflector.getAllAndOverride<boolean>(ALLOW_PENDING, [
      context.getHandler(),
      context.getClass(),
    ]);

    // A token outlives the account it was issued to. Without this look, a
    // rejected or deleted account kept full access until the token expired.
    // The one exception is the waiting account asking about its own status:
    // that answer is how the app finds out it was rejected.
    const status = await this.statusOf(payload.sub);
    if (status === null) {
      throw new UnauthorizedException('Invalid access token');
    }
    if (status === AccountStatus.REJECTED && !(payload.pending && allowed)) {
      throw new UnauthorizedException('Invalid access token');
    }

    // An account still waiting for approval carries a token that is valid but
    // powerless. Only a route that says so may accept it — anything else,
    // including anything added later, refuses it.
    if (payload.pending && !allowed) {
      throw new ForbiddenException('Your account is waiting for approval');
    }

    return true;
  }

  /** The account's status, or null when it no longer exists. */
  private async statusOf(userId: string): Promise<AccountStatus | null> {
    const now = Date.now();
    const cached = this.statuses.get(userId);
    if (cached && now - cached.at < STATUS_TTL_MS) return cached.status;

    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { status: true },
    });
    const status = user?.status ?? null;
    // Re-inserted so the oldest entry is always the first one in the map.
    this.statuses.delete(userId);
    this.statuses.set(userId, { status, at: now });
    if (this.statuses.size > MAX_CACHED) {
      const oldest = this.statuses.keys().next().value;
      if (oldest !== undefined) this.statuses.delete(oldest);
    }
    return status;
  }
}

function extractBearerToken(request: Request): string | undefined {
  const header = request.headers.authorization;
  if (!header) return undefined;
  const [scheme, token] = header.split(' ');
  return scheme === 'Bearer' ? token : undefined;
}

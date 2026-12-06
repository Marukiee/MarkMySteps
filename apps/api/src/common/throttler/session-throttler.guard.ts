import { Inject, Injectable } from '@nestjs/common';
import { JwtService } from '@nestjs/jwt';
import { ThrottlerGuard } from '@nestjs/throttler';
import { createHash } from 'node:crypto';

/**
 * Counts requests per session instead of per address.
 *
 * Everyone on this server shares one home connection, so an IP-wide limit was
 * really a limit on the household: a phone catching up after a day offline
 * used up the budget for the laptop next to it, and the app said "Too Many
 * Requests" for something nobody did wrong.
 *
 * Signed-in requests are keyed on the access token, which is per device and
 * rotates on its own. Anything without one still counts per address — that is
 * where login and register live, and those limits are the point.
 *
 * The token has to verify as a real access token first. Keyed on whatever
 * followed "Bearer", a made-up token per request would have been a fresh
 * budget every time, and every limit on login, register and the share unlock
 * would have been decoration.
 */
@Injectable()
export class SessionThrottlerGuard extends ThrottlerGuard {
  // Property injection keeps the base class constructor as it is. The JWT
  // module is global, so this resolves wherever the guard is registered.
  @Inject(JwtService) private readonly jwt!: JwtService;

  protected override async getTracker(req: Record<string, any>): Promise<string> {
    const auth = (req.headers as Record<string, string | undefined>)?.authorization;
    if (auth?.startsWith('Bearer ') && (await this.isAccessToken(auth.slice(7)))) {
      // Hashed, so the token itself is never a key in the storage map.
      const digest = createHash('sha256').update(auth.slice(7)).digest('hex');
      return `session:${digest.slice(0, 32)}`;
    }
    const ip = (req.ips as string[] | undefined)?.[0] ?? (req.ip as string | undefined);
    return `ip:${ip ?? 'unknown'}`;
  }

  /** Same test as JwtAuthGuard: signed by us, has a subject, carries no scope. */
  private async isAccessToken(token: string): Promise<boolean> {
    try {
      const payload = await this.jwt.verifyAsync<Record<string, unknown>>(token);
      return typeof payload.sub === 'string' && payload.sub.length > 0 && !('scope' in payload);
    } catch {
      return false;
    }
  }
}

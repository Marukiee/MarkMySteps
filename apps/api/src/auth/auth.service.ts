import {
  ConflictException,
  ForbiddenException,
  Injectable,
  UnauthorizedException,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { JwtService } from '@nestjs/jwt';
import { AccountStatus, UserRole } from '@prisma/client';
import * as argon2 from 'argon2';
import { createHash, randomBytes } from 'node:crypto';
import { PrismaService } from '../prisma/prisma.service';
import { CODE_ATTEMPTS, LoginAttemptsService, PASSWORD_ATTEMPTS } from './login-attempts.service';
import { assertStrongPassword } from './password-strength';
import { SecurityAlertsService } from './security-alerts.service';
import { revokeAllSessions } from './sessions';
import { mfaKey, tooManyAttempts, TwoFactorService } from './two-factor.service';
import { coded } from '../common/i18n';

export interface AuthTokens {
  accessToken: string;
  refreshToken: string;
}

export interface JwtPayload {
  sub: string; // user id
  email: string;
  /**
   * Present and true while the account is still waiting for an admin.
   *
   * A pending user gets a real token so the app can ask about its own status,
   * but the guard refuses that token everywhere except the handful of routes
   * that opt in. Denying by default is the point: forgetting to add a check to
   * a new endpoint leaves it closed, not open.
   */
  pending?: true;
}

/**
 * What sign-in answers when the password was right but the account has a second
 * step. The token proves the password, can do nothing else (the guard refuses
 * anything carrying a scope), and expires in a few minutes.
 */
export interface MfaChallenge {
  mfaRequired: true;
  mfaToken: string;
}

export interface RegisterResult extends AuthTokens {
  status: 'PENDING' | 'APPROVED';
}

const REFRESH_TOKEN_BYTES = 48;

/**
 * How many sign-ups may be waiting for a decision at once.
 *
 * This is a private server for you and the people you travel with, so the
 * honest number is small. Sitting at the cap is a signal in itself: either
 * there are requests to deal with, or someone is trying it on.
 */
const MAX_PENDING_REQUESTS = 15;

/**
 * How long after rotating a refresh token the old one is still answered.
 *
 * Long enough to cover a lost response and the retry that follows it, short
 * enough that a stolen token is worth almost nothing.
 */
const REFRESH_REPLAY_GRACE_MS = 60_000;

/** How long somebody has to type the code once the password was accepted. */
const MFA_TOKEN_TTL = '5m';

@Injectable()
export class AuthService {
  private readonly refreshTtlMs: number;

  constructor(
    private readonly prisma: PrismaService,
    private readonly jwt: JwtService,
    private readonly attempts: LoginAttemptsService,
    private readonly alerts: SecurityAlertsService,
    private readonly twoFactor: TwoFactorService,
    config: ConfigService,
  ) {
    this.refreshTtlMs = parseDuration(config.get<string>('REFRESH_TOKEN_EXPIRES_IN') ?? '30d');
  }

  /**
   * Signing up is a REQUEST, not an account.
   *
   * The row is created straight away (so the name and email are taken and the
   * password is stored hashed) but with PENDING status, which the guard treats
   * as "may do nothing". The one exception is the first account on a fresh
   * server: there would otherwise be nobody who could approve anybody.
   */
  async register(
    email: string,
    username: string,
    displayName: string,
    password: string,
  ): Promise<RegisterResult> {
    const normalizedEmail = email.trim().toLowerCase();
    const normalizedUsername = username.trim().toLowerCase();
    assertStrongPassword(password, [
      normalizedUsername,
      displayName,
      normalizedEmail.split('@')[0] ?? null,
    ]);
    const existing = await this.prisma.user.findFirst({
      where: { OR: [{ email: normalizedEmail }, { username: normalizedUsername }] },
    });
    if (existing) {
      // The message stays as it was: the apps from before the translation show it.
      throw new ConflictException(
        existing.email === normalizedEmail
          ? coded('An account with this email already exists', 'signup.emailTaken')
          : coded('This username is taken', 'signup.usernameTaken'),
      );
    }

    const first = (await this.prisma.user.count()) === 0;

    // A sign-up costs an admin a decision, so the queue has a ceiling. Without
    // one, anybody who can reach the server could bury the accounts screen
    // under thousands of rows and make real requests impossible to find. The
    // per-IP rate limit sits in front of this; the cap is what holds when the
    // requests come from many addresses at once.
    if (!first) {
      const waiting = await this.prisma.user.count({
        where: { status: AccountStatus.PENDING },
      });
      if (waiting >= MAX_PENDING_REQUESTS) {
        throw new ForbiddenException(
          coded(
            'Er staan te veel aanvragen open op deze server. Probeer het later opnieuw.',
            'signup.tooManyPending',
          ),
        );
      }
    }
    const passwordHash = await argon2.hash(password, { type: argon2.argon2id });
    let user;
    try {
      user = await this.prisma.user.create({
        data: {
          email: normalizedEmail,
          username: normalizedUsername,
          displayName: displayName.trim(),
          passwordHash,
          role: first ? UserRole.ADMIN : UserRole.USER,
          status: first ? AccountStatus.APPROVED : AccountStatus.PENDING,
          approvalSeen: first,
          decidedAt: first ? new Date() : null,
        },
      });
    } catch (err) {
      // The look-up above and this insert are not one step: the same name or
      // email arriving at the same moment passes the first and hits the
      // unique index here. That is the same answer, not a server error.
      if ((err as { code?: string })?.code === 'P2002') {
        const target = (err as { meta?: { target?: unknown } }).meta?.target;
        const onEmail = Array.isArray(target) ? target.includes('email') : String(target ?? '').includes('email');
        throw new ConflictException(
          onEmail
            ? coded('An account with this email already exists', 'signup.emailTaken')
            : coded('This username is taken', 'signup.usernameTaken'),
        );
      }
      throw err;
    }
    if (!first) await this.alerts.accountRequested(user.id);

    return {
      ...(await this.issueTokens(user.id, user.email, user.status)),
      status: first ? 'APPROVED' : 'PENDING',
    };
  }

  /**
   * What a waiting account is allowed to ask: whether it is still waiting.
   *
   * Answered from the database rather than from the token, so an approval takes
   * effect immediately and a rejection cannot be sat out with an old token.
   */
  async approvalStatus(userId: string): Promise<{
    status: AccountStatus;
    /** True the first time the app sees an approval, so it can say so once. */
    justApproved: boolean;
  }> {
    const user = await this.prisma.user.findUnique({ where: { id: userId } });
    if (!user) throw new UnauthorizedException('Account no longer exists');
    const justApproved = user.status === AccountStatus.APPROVED && !user.approvalSeen;
    if (justApproved) {
      await this.prisma.user.update({
        where: { id: user.id },
        data: { approvalSeen: true },
      });
    }
    return { status: user.status, justApproved };
  }

  /**
   * `identifier` is an email address or a username.
   *
   * Answers with tokens, or, when the account has a second step, with a
   * challenge to be answered at `loginMfa`.
   */
  async login(identifier: string, password: string): Promise<AuthTokens | MfaChallenge> {
    const normalized = identifier.trim().toLowerCase();

    // Before anything is looked up, so a locked name costs the same whether or
    // not the account exists.
    const locked = this.attempts.lockedForMs(normalized);
    if (locked > 0) throw tooManyAttempts(locked);

    const user = await this.prisma.user.findFirst({
      where: normalized.includes('@') ? { email: normalized } : { username: normalized },
    });

    // Verify against a dummy hash when the user doesn't exist, so response
    // timing doesn't reveal which emails are registered.
    const hash = user?.passwordHash ?? DUMMY_ARGON2_HASH;
    const valid = await argon2.verify(hash, password).catch(() => false);

    if (!user || !valid) {
      const { justLocked, failures } = this.attempts.recordFailure(normalized, PASSWORD_ATTEMPTS);
      if (justLocked && user) {
        await this.alerts.loginTrouble(user, 'password', failures, PASSWORD_ATTEMPTS.lockMs / 60_000);
      }
      throw new UnauthorizedException('Invalid email or password');
    }
    this.attempts.recordSuccess(normalized);
    if (user.status === AccountStatus.REJECTED) {
      throw new ForbiddenException('This account has not been approved');
    }

    // The password alone is not enough for this account: hand back a token that
    // proves it was right, and wait for the code.
    if (user.totpEnabledAt) {
      const mfaToken = await this.jwt.signAsync(
        { scope: 'mfa', sub: user.id },
        { expiresIn: MFA_TOKEN_TTL },
      );
      return { mfaRequired: true, mfaToken };
    }

    // A pending account may sign in — it just gets a token that can do nothing
    // but ask whether it is still pending. Refusing the login outright would
    // leave the app with no way to find out it had been approved.
    return this.issueTokens(user.id, user.email, user.status);
  }

  /** The second half of sign-in: the code from the app (or a recovery code). */
  async loginMfa(mfaToken: string, code: string): Promise<AuthTokens> {
    let payload: { scope?: unknown; sub?: unknown };
    try {
      payload = await this.jwt.verifyAsync(mfaToken);
    } catch {
      throw new UnauthorizedException('Sign in again');
    }
    if (payload.scope !== 'mfa' || typeof payload.sub !== 'string') {
      throw new UnauthorizedException('Sign in again');
    }

    const key = mfaKey(payload.sub);
    const locked = this.attempts.lockedForMs(key);
    if (locked > 0) throw tooManyAttempts(locked);

    const user = await this.prisma.user.findUnique({ where: { id: payload.sub } });
    if (!user || !user.totpEnabledAt) throw new UnauthorizedException('Sign in again');

    if (!(await this.twoFactor.verifySecondFactor(user, code))) {
      const { justLocked, failures } = this.attempts.recordFailure(key, CODE_ATTEMPTS);
      if (justLocked) {
        await this.alerts.loginTrouble(user, 'code', failures, CODE_ATTEMPTS.lockMs / 60_000);
      }
      throw new UnauthorizedException('That code is not right');
    }
    this.attempts.recordSuccess(key);
    if (user.status === AccountStatus.REJECTED) {
      throw new ForbiddenException('This account has not been approved');
    }
    return this.issueTokens(user.id, user.email, user.status);
  }

  /**
   * Rotates the refresh token: the presented token is revoked and a new pair
   * is issued. Reuse of an already-revoked token revokes the whole family
   * (all sessions of the user) — standard replay-attack containment.
   */
  async refresh(rawToken: string): Promise<AuthTokens> {
    const tokenHash = hashToken(rawToken);
    const stored = await this.prisma.refreshToken.findUnique({
      where: { tokenHash },
      include: { user: true },
    });

    if (!stored || stored.expiresAt < new Date()) {
      throw new UnauthorizedException('Invalid refresh token');
    }

    if (stored.revokedAt) {
      return this.answerRevoked(stored);
    }

    // Conditional, so two refreshes with the same token cannot both be the one
    // that swaps it. The loser is looked at again below: if the winner swapped
    // it a moment ago it is the lost-reply case, and anything else is refused.
    const rotatedAt = new Date();
    const swapped = await this.prisma.refreshToken.updateMany({
      where: { id: stored.id, revokedAt: null },
      data: { revokedAt: rotatedAt, rotatedAt },
    });
    if (swapped.count === 0) {
      const again = await this.prisma.refreshToken.findUnique({
        where: { tokenHash },
        include: { user: true },
      });
      if (!again?.revokedAt) throw new UnauthorizedException('Invalid refresh token');
      return this.answerRevoked(again);
    }

    if (stored.user.status === AccountStatus.REJECTED) {
      throw new ForbiddenException('This account has not been approved');
    }
    // Read from the row, not carried over from the old token: refreshing is
    // how a just-approved session is upgraded to a full one.
    return this.issueTokens(stored.user.id, stored.user.email, stored.user.status);
  }

  private async answerRevoked(stored: {
    userId: string;
    rotatedAt: Date | null;
    user: { id: string; email: string; status: AccountStatus };
  }): Promise<AuthTokens> {
    // A token that was rotated moments ago is almost never an attack: it is
    // the same phone asking again because the answer never arrived — a tunnel,
    // a killed WebView, a dropped connection. Treating that as replay logged
    // people out of a perfectly good session. Outside the window the old
    // behaviour stands: revoke every token this user has.
    //
    // Only a token that was swapped for a new one gets this. One revoked on
    // purpose (logout, a password change, an admin) must stop working at once:
    // a grace period there is a minute in which whoever stole it can still
    // trade it for a fresh pair, and the new one is as good as the old.
    const rotatedRecently =
      stored.rotatedAt !== null && Date.now() - stored.rotatedAt.getTime() < REFRESH_REPLAY_GRACE_MS;
    if (!rotatedRecently) {
      await revokeAllSessions(this.prisma, stored.userId);
      throw new UnauthorizedException('Invalid refresh token');
    }
    if (stored.user.status === AccountStatus.REJECTED) {
      throw new ForbiddenException('This account has not been approved');
    }
    return this.issueTokens(stored.user.id, stored.user.email, stored.user.status);
  }

  async logout(rawToken: string): Promise<void> {
    await this.prisma.refreshToken.updateMany({
      where: { tokenHash: hashToken(rawToken), revokedAt: null },
      data: { revokedAt: new Date() },
    });
  }

  private async issueTokens(
    userId: string,
    email: string,
    status: AccountStatus,
  ): Promise<AuthTokens> {
    const payload: JwtPayload = { sub: userId, email };
    if (status !== AccountStatus.APPROVED) payload.pending = true;
    const accessToken = await this.jwt.signAsync(payload);

    const refreshToken = randomBytes(REFRESH_TOKEN_BYTES).toString('base64url');
    await this.prisma.refreshToken.create({
      data: {
        tokenHash: hashToken(refreshToken),
        userId,
        expiresAt: new Date(Date.now() + this.refreshTtlMs),
      },
    });

    return { accessToken, refreshToken };
  }
}

/** SHA-256 is sufficient for high-entropy random tokens (not passwords). */
function hashToken(raw: string): string {
  return createHash('sha256').update(raw).digest('hex');
}

/** Pre-computed argon2id hash of a random string; used for timing-safe login. */
const DUMMY_ARGON2_HASH =
  '$argon2id$v=19$m=65536,t=3,p=4$c29tZXNhbHRzb21lc2FsdA$WCHXI+PBFVzNS9G7yNQ7dmO4CI/BRnAvhAJl45yJ9V0';

function parseDuration(value: string): number {
  const match = /^(\d+)([smhd])$/.exec(value.trim());
  if (!match) {
    throw new Error(`Invalid duration "${value}" — expected e.g. "15m", "30d"`);
  }
  const amount = Number(match[1]);
  const unit = { s: 1_000, m: 60_000, h: 3_600_000, d: 86_400_000 }[match[2] as 's' | 'm' | 'h' | 'd'];
  return amount * unit;
}

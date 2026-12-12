import { ForbiddenException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { UserRole } from '@prisma/client';
import { CryptoService } from '../common/crypto/crypto.service';
import { LoginAttemptsService } from '../auth/login-attempts.service';
import { SecurityAlertsService } from '../auth/security-alerts.service';
import { base32Encode, totpCode } from '../auth/totp';
import { TwoFactorService } from '../auth/two-factor.service';
import { AdminService } from './admin.service';

const crypto = new CryptoService({
  getOrThrow: () => Buffer.alloc(32, 7).toString('base64'),
} as unknown as ConfigService);
const SECRET = base32Encode(Buffer.from('12345678901234567890'));

/** An admin service whose acting admin has two-step sign-in on (or off), and a target of the given role. */
function build(targetRole: UserRole, adminHasApp = true) {
  const admin = {
    id: 'admin',
    email: 'admin@example.com',
    username: 'admin',
    totpSecretEnc: adminHasApp ? crypto.encrypt(SECRET) : null,
    totpEnabledAt: adminHasApp ? new Date() : null,
    totpLastStep: null,
  };
  const prisma = {
    user: {
      findUnique: jest.fn(async ({ where }: { where: { id: string } }) =>
        where.id === 'admin' ? admin : { id: where.id, role: targetRole },
      ),
      findUniqueOrThrow: jest.fn(async () => ({ passwordHash: 'not-a-real-hash' })),
      updateMany: jest.fn(async () => ({ count: 1 })),
      update: jest.fn(async () => ({})),
    },
    recoveryCode: { updateMany: jest.fn(async () => ({ count: 0 })) },
  };
  const twoFactor = new TwoFactorService(
    prisma as never,
    crypto,
    new LoginAttemptsService(),
    { loginTrouble: jest.fn() } as unknown as SecurityAlertsService,
  );
  return { service: new AdminService(prisma as never, twoFactor), prisma };
}

describe('AdminService.setRole', () => {
  it("makes someone admin with a current code from the acting admin's app", async () => {
    const { service, prisma } = build(UserRole.USER);
    await service.setRole('sanne', UserRole.ADMIN, 'admin', { code: totpCode(SECRET) });
    expect(prisma.user.update).toHaveBeenCalledWith({ where: { id: 'sanne' }, data: { role: UserRole.ADMIN } });
  });

  it('asks for the code first, and refuses a wrong one, with 403 and nothing changed', async () => {
    const { service, prisma } = build(UserRole.USER);
    await expect(service.setRole('sanne', UserRole.ADMIN, 'admin')).rejects.toMatchObject({
      response: { code: 'admin.codeRequired' },
    });
    await expect(service.setRole('sanne', UserRole.ADMIN, 'admin', { code: '000000' })).rejects.toBeInstanceOf(
      ForbiddenException,
    );
    expect(prisma.user.update).not.toHaveBeenCalled();
  });

  it('asks for the password when the acting admin has no two-step sign-in', async () => {
    const { service, prisma } = build(UserRole.USER, false);
    await expect(service.setRole('sanne', UserRole.ADMIN, 'admin')).rejects.toMatchObject({
      response: { code: 'admin.passwordRequired' },
    });
    await expect(
      service.setRole('sanne', UserRole.ADMIN, 'admin', { password: 'wrong password' }),
    ).rejects.toMatchObject({ response: { code: 'admin.wrongPassword' } });
    expect(prisma.user.update).not.toHaveBeenCalled();
  });

  it('takes an admin back to a user without asking', async () => {
    const { service, prisma } = build(UserRole.ADMIN);
    await service.setRole('sanne', UserRole.USER, 'admin');
    expect(prisma.user.update).toHaveBeenCalledWith({ where: { id: 'sanne' }, data: { role: UserRole.USER } });
  });
});

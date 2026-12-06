import { BadRequestException, Controller, Get, Headers, Param, Req, Res, UnauthorizedException } from '@nestjs/common';
import { JwtService } from '@nestjs/jwt';
import { Throttle } from '@nestjs/throttler';
import type { Request, Response } from 'express';
import { ShareService } from '../share/share.service';
import { ProxyKind, ProxyService } from './proxy.service';

const KINDS: Record<string, ProxyKind> = {
  'weather/forecast': 'forecast',
  'weather/archive': 'archive',
  'places/search': 'search',
  'places/reverse': 'reverse',
};

/**
 * GET /api/proxy/weather/forecast, /weather/archive, /places/search and
 * /places/reverse take the same query as Open-Meteo and Photon and answer with
 * theirs. Only for a signed-in account or a visitor of a share link: this is no
 * open relay for anybody on the internet.
 */
@Controller('proxy')
export class ProxyController {
  constructor(
    private readonly proxy: ProxyService,
    private readonly jwt: JwtService,
    private readonly share: ShareService,
  ) {}

  @Get(':group/:what')
  @Throttle({ default: { ttl: 60_000, limit: 240 } })
  async relay(
    @Param('group') group: string,
    @Param('what') what: string,
    @Req() req: Request,
    @Res() res: Response,
    @Headers('authorization') authorization?: string,
    @Headers('x-share-token') shareToken?: string,
  ): Promise<void> {
    const kind = KINDS[`${group}/${what}`];
    if (!kind) throw new BadRequestException('Unknown service');
    await this.assertAllowed(authorization, shareToken);
    const query = req.url.includes('?') ? req.url.slice(req.url.indexOf('?') + 1) : '';
    if (query.length === 0 || query.length > 1500) throw new BadRequestException('Bad query');
    const answer = await this.proxy.get(kind, query);
    res.status(answer.status).type(answer.type).setHeader('Cache-Control', 'private, max-age=600');
    res.send(answer.body);
  }

  private async assertAllowed(authorization?: string, shareToken?: string): Promise<void> {
    if (authorization?.startsWith('Bearer ')) {
      try {
        const payload = await this.jwt.verifyAsync<Record<string, unknown>>(authorization.slice(7));
        if (typeof payload.sub === 'string' && !('scope' in payload)) return;
      } catch {
        /* fall through to the share token */
      }
    }
    if (shareToken) {
      try {
        await this.share.verifyToken(shareToken);
        return;
      } catch {
        /* refused below */
      }
    }
    throw new UnauthorizedException('Sign in or open a share link first');
  }
}

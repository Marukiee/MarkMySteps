import { BadGatewayException, Injectable, Logger } from '@nestjs/common';

/** What the apps ask through this server instead of straight from the phone or the browser. */
export type ProxyKind = 'forecast' | 'archive' | 'search' | 'reverse';

const UPSTREAM: Record<ProxyKind, string> = {
  forecast: 'https://api.open-meteo.com/v1/forecast',
  archive: 'https://archive-api.open-meteo.com/v1/archive',
  search: 'https://photon.komoot.io/api/',
  reverse: 'https://photon.komoot.io/reverse',
};

/**
 * How long an answer is good for. The weather of a day that is over does not
 * change, nor does the name of a place; a forecast does, so it is kept for half
 * an hour.
 */
const TTL_MS: Record<ProxyKind, number> = {
  forecast: 30 * 60 * 1000,
  archive: 30 * 24 * 60 * 60 * 1000,
  search: 30 * 24 * 60 * 60 * 1000,
  reverse: 30 * 24 * 60 * 60 * 1000,
};

const MAX_ENTRIES = 5000;
const TIMEOUT_MS = 8000;

export interface ProxyAnswer {
  status: number;
  type: string;
  body: string;
}

/**
 * Weather and place names, asked by this server for the apps (Mark): the phone
 * and the browser then only ever talk to your own server, and the places and
 * days of a trip do not go to third parties from every device that opens it.
 *
 * Efficient on purpose: every answer is kept (by the full upstream address) for
 * as long as it stays true, and the same question asked by several devices at
 * once goes upstream once. The apps fall back to asking themselves when this
 * server does not answer.
 */
@Injectable()
export class ProxyService {
  private readonly logger = new Logger(ProxyService.name);
  private readonly cache = new Map<string, { answer: ProxyAnswer; until: number }>();
  private readonly inFlight = new Map<string, Promise<ProxyAnswer>>();

  /** Overridable, so tests do not have to wait half an hour. */
  protected now(): number {
    return Date.now();
  }

  async get(kind: ProxyKind, query: string): Promise<ProxyAnswer> {
    const url = `${UPSTREAM[kind]}?${query}`;
    const hit = this.cache.get(url);
    if (hit && hit.until > this.now()) {
      // Most recently used goes to the back, so the oldest is the first to go.
      this.cache.delete(url);
      this.cache.set(url, hit);
      return hit.answer;
    }
    const running = this.inFlight.get(url);
    if (running) return running;

    const task = this.fetchUpstream(url)
      .then((answer) => {
        // Only a real answer is kept; a failure is asked again next time.
        if (answer.status >= 200 && answer.status < 300) this.remember(url, answer, TTL_MS[kind]);
        return answer;
      })
      .finally(() => this.inFlight.delete(url));
    this.inFlight.set(url, task);
    return task;
  }

  private async fetchUpstream(url: string): Promise<ProxyAnswer> {
    try {
      const res = await fetch(url, {
        headers: { accept: 'application/json', 'user-agent': 'MarkMySteps (self-hosted)' },
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });
      return {
        status: res.status,
        type: res.headers.get('content-type') ?? 'application/json',
        body: await res.text(),
      };
    } catch (err) {
      this.logger.warn(`Upstream ${new URL(url).host} did not answer: ${String(err)}`);
      throw new BadGatewayException('The weather or place service did not answer');
    }
  }

  private remember(url: string, answer: ProxyAnswer, ttl: number): void {
    this.cache.set(url, { answer, until: this.now() + ttl });
    while (this.cache.size > MAX_ENTRIES) {
      const oldest = this.cache.keys().next().value;
      if (oldest === undefined) break;
      this.cache.delete(oldest);
    }
  }
}

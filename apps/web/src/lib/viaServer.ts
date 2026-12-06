import { getAccessToken, getServerBase } from '../api/client';
import { isLocalMode } from './localMode';

/** The weather and place addresses the app asks, and where your own server answers the same question. */
const ROUTES: [upstream: string, relay: string][] = [
  ['https://api.open-meteo.com/v1/forecast', '/api/proxy/weather/forecast'],
  ['https://archive-api.open-meteo.com/v1/archive', '/api/proxy/weather/archive'],
  ['https://photon.komoot.io/api/', '/api/proxy/places/search'],
  ['https://photon.komoot.io/reverse', '/api/proxy/places/reverse'],
];

let shareToken: string | null = null;

/** A share-link visitor has no session; the relay takes their link's token instead. */
export function setRelayShareToken(token: string | null): void {
  shareToken = token;
}

/**
 * fetch() for a weather or place address, asked through your own server first
 * (Mark): then the browser only talks to your server and the places and days of
 * a trip do not go to third parties from every device. When the server does not
 * answer (down, an older version without the relay) the address is asked
 * directly, as before. The server keeps answers, so asking it is also cheaper.
 */
export async function fetchViaServer(url: URL | string, init: RequestInit = {}): Promise<Response> {
  const address = String(url);
  const route = ROUTES.find(([upstream]) => address.startsWith(`${upstream}?`));
  const token = getAccessToken();
  const auth: Record<string, string> | null = token
    ? { authorization: `Bearer ${token}` }
    : shareToken
      ? { 'x-share-token': shareToken }
      : null;
  if (route && auth && !isLocalMode()) {
    try {
      const res = await fetch(`${getServerBase()}${route[1]}${address.slice(route[0].length)}`, {
        ...init,
        headers: { ...(init.headers as Record<string, string> | undefined), ...auth },
      });
      // A real answer (also "nothing found") is the answer. A server without the
      // relay (404), a refused session, a limit or trouble upstream: ask directly.
      if (res.ok) return res;
    } catch (err) {
      if ((err as { name?: string }).name === 'AbortError') throw err;
    }
  }
  return fetch(url, init);
}

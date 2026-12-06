/**
 * Minimal fetch wrapper with JWT handling: attaches the access token,
 * transparently refreshes once on 401, and logs out when refresh fails.
 */

import { Capacitor } from '@capacitor/core';
import { DEFAULT_SERVER_URL } from '../config';
import { mediaSrc } from '../lib/gallery';
import { isLocalMode } from '../lib/localMode';
import { getLang, hasKey, t, tDynamic } from '../i18n';
import {
  cacheGetJson,
  cachePutJson,
  thumbCacheMatch,
  thumbCachePut,
} from '../lib/offlineCache';

const ACCESS_KEY = 'mms.access';
const REFRESH_KEY = 'mms.refresh';
const SERVER_KEY = 'mms.server';

/**
 * In the browser/PWA the API lives on the same origin (empty base). The
 * Android app is served from its own WebView origin, so it needs the full
 * server URL. It defaults to DEFAULT_SERVER_URL so a fresh install just
 * works; without this the app would fetch its own bundled index.html and
 * choke on "Unexpected token '<'".
 */
export function getServerBase(): string {
  const stored = localStorage.getItem(SERVER_KEY);
  if (stored) return stored;
  // In the native app the WebView origin is not the API — default to the
  // real server. On the web the API is same-origin (empty base).
  return Capacitor.isNativePlatform() ? DEFAULT_SERVER_URL : '';
}

export function setServerBase(url: string): void {
  localStorage.setItem(SERVER_KEY, url.replace(/\/+$/, ''));
}

/** `expired`: the server ended the session, the person did not sign out. */
let onLogout: ((expired?: boolean) => void) | null = null;

export function setLogoutHandler(handler: (expired?: boolean) => void): void {
  onLogout = handler;
}

export function getAccessToken(): string | null {
  return localStorage.getItem(ACCESS_KEY);
}

export function setTokens(access: string, refresh: string): void {
  localStorage.setItem(ACCESS_KEY, access);
  localStorage.setItem(REFRESH_KEY, refresh);
}

export function clearTokens(): void {
  localStorage.removeItem(ACCESS_KEY);
  localStorage.removeItem(REFRESH_KEY);
}

export function isLoggedIn(): boolean {
  return getAccessToken() !== null;
}

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    message: string,
    /** The server's name for what went wrong (`password.tooShort`), when it gave one. */
    public readonly code?: string,
  ) {
    super(message);
  }
}

/** What an error answer of the server says, as JSON. */
interface ErrorBody {
  message?: string | string[];
  code?: string;
  params?: Record<string, string | number>;
}

/**
 * The sentence to show for an error answer of the server.
 *
 * The server names what went wrong with a code and says it in English; the
 * app has the words for each code in every language. A code the app does not
 * know yet (a newer server) falls back to the server's own English.
 */
export function apiErrorText(status: number, body: ErrorBody | null): string {
  const key = body?.code ? `apiError.${body.code}` : null;
  if (key && hasKey(key)) return tDynamic(key, body?.params);
  const message = body?.message;
  if (Array.isArray(message)) return message.join(', ');
  return message ?? t('app.error.status', { status });
}

/** Builds the ApiError for a failed response, reading its body if it has one. */
export async function apiErrorFrom(res: Response): Promise<ApiError> {
  let body: ErrorBody | null = null;
  try {
    body = (await res.json()) as ErrorBody;
  } catch {
    /* not JSON: the status says it all */
  }
  return new ApiError(res.status, apiErrorText(res.status, body), body?.code);
}

/**
 * Whether the server answered the last request. GETs fall back to the offline
 * cache below, so the app keeps working without a server — but writes don't,
 * and the UI has to be able to say so.
 */
let serverReachable = true;
const reachabilityListeners = new Set<(ok: boolean) => void>();

export function isServerReachable(): boolean {
  return serverReachable;
}

export function onServerReachability(fn: (ok: boolean) => void): () => void {
  reachabilityListeners.add(fn);
  return () => reachabilityListeners.delete(fn);
}

function setReachable(ok: boolean): void {
  if (ok === serverReachable) return;
  serverReachable = ok;
  for (const fn of reachabilityListeners) fn(ok);
}

/**
 * What came of trying to swap the refresh token for a fresh pair.
 *
 * The difference between the last two is the difference between "this session
 * is over" and "the server could not answer just now", and only the first of
 * those may sign someone out. Treating them alike is what logged people out on
 * a bad connection or the moment a rate limit was hit.
 */
export type RefreshOutcome = 'ok' | 'invalid' | 'unavailable';

let refreshPromise: Promise<RefreshOutcome> | null = null;

export async function tryRefresh(): Promise<RefreshOutcome> {
  // Collapse concurrent 401s into a single refresh call.
  refreshPromise ??= (async () => {
    const refreshToken = localStorage.getItem(REFRESH_KEY);
    if (!refreshToken) return 'invalid';
    try {
      const res = await fetch(`${getServerBase()}/api/auth/refresh`, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ refreshToken }),
      });
      // 401/403 is the server saying this token is dead. Anything else it says
      // (429, 500, a gateway in the way) says nothing about the session.
      if (!res.ok) return res.status === 401 || res.status === 403 ? 'invalid' : 'unavailable';
      const tokens = (await res.json()) as { accessToken: string; refreshToken: string };
      setTokens(tokens.accessToken, tokens.refreshToken);
      return 'ok';
    } catch {
      return 'unavailable';
    } finally {
      refreshPromise = null;
    }
  })();
  return refreshPromise;
}

/**
 * Answers worth waiting a moment for rather than failing on: a rate limit the
 * server will lift by itself, and a server that is briefly not there.
 */
function isTransient(status: number, method: string): boolean {
  if (status === 429 || status === 503) return true;
  // A gateway error says nothing about whether the server already handled the
  // request, so only a read may be repeated: repeating a POST could create the
  // same comment, link or trip twice.
  const idempotent = method === 'GET' || method === 'HEAD';
  return idempotent && (status === 502 || status === 504);
}

const MAX_TRANSIENT_RETRIES = 2;

/** Seconds the server asked for, if it named one; otherwise a growing pause. */
function retryDelayMs(res: Response, attempt: number): number {
  const header = Number(res.headers.get('retry-after'));
  if (Number.isFinite(header) && header > 0) return Math.min(header * 1000, 10_000);
  return 800 * 2 ** attempt;
}

const sleep = (ms: number) => new Promise((resolve) => window.setTimeout(resolve, ms));

/**
 * Answers that must never be served from the offline cache. The invite popup
 * is told once and then marked seen on the server; a cached copy would keep
 * announcing trips you have already been told about.
 */
const NEVER_CACHED = ['/trips/invites'];

function cacheable(path: string): boolean {
  return !NEVER_CACHED.some((p) => path.startsWith(p));
}

export async function api<T>(
  path: string,
  options: { method?: string; body?: unknown; formData?: FormData } = {},
  isRetry = false,
  transientTries = 0,
): Promise<T> {
  // Without a server every request is answered on the device, using the same
  // paths and the same shapes — so nothing above this line knows the
  // difference. See localBackend.
  if (isLocalMode()) {
    // Loaded on demand: the on-device backend is a whole second implementation
    // of the API, and a session that talks to a server never touches it.
    const { localRequest } = await import('../lib/localBackend');
    return localRequest<T>(path, options);
  }

  const token = getAccessToken();
  const method = options.method ?? 'GET';
  const isGet = method === 'GET';

  let res: Response;
  try {
    res = await fetch(`${getServerBase()}/api${path}`, {
      method,
      headers: {
        ...(token ? { authorization: `Bearer ${token}` } : {}),
        ...(options.body !== undefined ? { 'content-type': 'application/json' } : {}),
        // So whatever the server writes itself (a notification) is in the app's language.
        'accept-language': getLang(),
      },
      body:
        options.formData ?? (options.body !== undefined ? JSON.stringify(options.body) : undefined),
    });
  } catch (netError) {
    setReachable(false);
    // No network: fall back to the offline read cache for GETs.
    if (isGet && cacheable(path)) {
      const cached = await cacheGetJson<T>(path);
      if (cached !== null) return cached;
    }
    throw netError;
  }
  // An HTTP answer of any kind means the server is there.
  setReachable(true);

  // Coming back from a day offline, everything asks at once — the queued
  // writes, the trip, the points of today — and the rate limit trips. Waiting
  // out the limit is the whole fix; "Too Many Requests" was never a message
  // for a person to read.
  if (isTransient(res.status, method.toUpperCase()) && transientTries < MAX_TRANSIENT_RETRIES) {
    await sleep(retryDelayMs(res, transientTries));
    return api<T>(path, options, isRetry, transientTries + 1);
  }

  if (res.status === 401 && !isRetry && !path.startsWith('/auth/')) {
    const outcome = await tryRefresh();
    if (outcome === 'ok') {
      return api<T>(path, options, true);
    }
    // Only a server that refused the refresh token ends the session. A refresh
    // that could not be made at all leaves it alone: the connection comes back
    // long before a 30-day token expires.
    if (outcome === 'invalid') {
      clearTokens();
      onLogout?.(true);
      throw new ApiError(401, t('app.error.sessionExpired'));
    }
    throw new ApiError(503, t('app.error.serverUnreachable'));
  }

  if (!res.ok) throw await apiErrorFrom(res);

  if (res.status === 204) return undefined as T;
  const data = (await res.json()) as T;
  // Keep a copy of GET responses for offline viewing of opened trips.
  if (isGet && cacheable(path)) void cachePutJson(path, data);
  return data;
}

// Thumbnails go through a small concurrency gate: photo-heavy trips would
// otherwise fire hundreds of parallel fetches and freeze the UI.
const MAX_CONCURRENT_BLOBS = 6;
let activeBlobFetches = 0;
const blobQueue: (() => void)[] = [];

function acquireBlobSlot(): Promise<void> {
  if (activeBlobFetches < MAX_CONCURRENT_BLOBS) {
    activeBlobFetches++;
    return Promise.resolve();
  }
  return new Promise((resolve) => blobQueue.push(resolve));
}

function releaseBlobSlot(): void {
  const next = blobQueue.shift();
  if (next) next();
  else activeBlobFetches--;
}

/** Authorized binary fetch → object URL (for Immich thumbnail proxying). */
/** `/media/<encoded content:// uri>/thumbnail` — how local media is addressed.
 *  The optional query is the rendition the caller wants (`?size=thumbnail`);
 *  a file on this phone has only one, so it is matched and ignored. */
const LOCAL_MEDIA = /^\/media\/(.+)\/thumbnail(?:\?.*)?$/;
/** `/media/device:<encoded content:// uri>/thumbnail` — a file on this phone. */
const DEVICE_MEDIA = /^\/media\/device:(.+)\/thumbnail(?:\?.*)?$/;

export async function fetchBlobUrl(path: string): Promise<string> {
  // A photo the server has never been given: signed in or not, it is on this
  // phone, so it is read from this phone. Checked before anything else — the
  // server has no idea this id exists and would answer 404.
  const device = DEVICE_MEDIA.exec(path);
  if (device) return mediaSrc(decodeURIComponent(device[1]!));
  // A local photo is not fetched at all: its id IS its content URI, and the
  // WebView can stream that straight into an <img> through Capacitor's file
  // bridge. Pulling hundreds of full images across the bridge as blobs would
  // be the slow way to arrive at the same picture.
  if (isLocalMode()) {
    const match = LOCAL_MEDIA.exec(path);
    if (match) return mediaSrc(decodeURIComponent(match[1]!));
    throw new ApiError(404, t('app.error.noImage'));
  }
  await acquireBlobSlot();
  try {
    const token = getAccessToken();
    let res: Response;
    try {
      res = await fetch(`${getServerBase()}/api${path}`, {
        headers: token ? { authorization: `Bearer ${token}` } : {},
      });
    } catch (netError) {
      // Offline: serve the thumbnail from cache if we've seen it before.
      const cached = await thumbCacheMatch(path);
      if (cached) return URL.createObjectURL(await cached.blob());
      throw netError;
    }
    if (!res.ok) {
      const cached = await thumbCacheMatch(path);
      if (cached) return URL.createObjectURL(await cached.blob());
      throw new ApiError(res.status, t('app.error.imageFailed'));
    }
    // Cache a copy for offline viewing (clone before reading the body).
    void thumbCachePut(path, res.clone());
    return URL.createObjectURL(await res.blob());
  } finally {
    releaseBlobSlot();
  }
}

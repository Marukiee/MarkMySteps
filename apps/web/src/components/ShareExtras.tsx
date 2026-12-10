import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { CSSProperties } from 'react';
import { intlLocale, t } from '../i18n';
import { photoDay } from '../lib/photoDay';
import { fetchNow, type WeatherNow } from '../lib/weather';
import { androidIntent, followLink, phoneOf, shareUrlOf } from '../lib/openInApp';
import { Flag } from './Flag';
import { Icon } from './Icon';
import { useExit } from '../lib/useExit';

/** Today in the visitor's own calendar, yyyy-mm-dd. */
function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

const DAY_MS = 86_400_000;
const dayNumber = (from: string, to: string) =>
  Math.round((Date.parse(`${to}T12:00:00Z`) - Date.parse(`${from}T12:00:00Z`)) / DAY_MS) + 1;

/** Whether the trip is on right now: today falls between its first and last day. */
export function tripIsOn(startDate: string, endDate: string): boolean {
  const now = today();
  return now >= startDate.slice(0, 10) && now <= endDate.slice(0, 10);
}

export interface NowPlace {
  name: string;
  flag: string | null;
  lat: number | null;
  lon: number | null;
}

/**
 * Where they are now (Mark): only while the trip is on, a tile in the cover's tone with the place they are at
 * today, which day of the trip it is, the clock there and the weather there. The place is today's stop, never a
 * live position: a share link says where the trip is, not where a person stands.
 */
export function ShareNow({
  startDate,
  endDate,
  place,
  onOpen,
}: {
  startDate: string;
  endDate: string;
  place: NowPlace | null;
  onOpen?: () => void;
}) {
  const [weather, setWeather] = useState<WeatherNow | null>(null);
  const [, setTick] = useState(0);
  const lat = place?.lat ?? null;
  const lon = place?.lon ?? null;
  useEffect(() => {
    if (lat === null || lon === null) return;
    let gone = false;
    void fetchNow(lat, lon).then((w) => {
      if (!gone) setWeather(w);
    });
    return () => {
      gone = true;
    };
  }, [lat, lon]);
  // The clock there moves on while the page is open.
  useEffect(() => {
    const timer = window.setInterval(() => setTick((n) => n + 1), 30_000);
    return () => window.clearInterval(timer);
  }, []);

  if (!tripIsOn(startDate, endDate) || !place) return null;
  const day = dayNumber(startDate.slice(0, 10), today());
  const total = dayNumber(startDate.slice(0, 10), endDate.slice(0, 10));
  const clock = weather ? new Date(Date.now() + weather.utcOffsetSeconds * 1000).toISOString().slice(11, 16) : null;
  return (
    <button type="button" className="share-now" onClick={onOpen} disabled={!onOpen}>
      <span className="share-now-live">
        <span className="share-now-pulse" aria-hidden="true" />
        {t('share.now.label')}
      </span>
      <span className="share-now-place">
        <Flag code={place.flag} size={22} />
        <span className="share-now-name">{place.name}</span>
      </span>
      <span className="share-now-meta">
        <span>{t('share.now.day', { day, total })}</span>
        {clock && <span>{t('share.now.clock', { time: clock })}</span>}
        {weather && (
          <span>
            {weather.emoji} {weather.temperature}°
          </span>
        )}
      </span>
    </button>
  );
}

interface RailPhoto {
  id: string;
  takenAt: string;
  takenAtLocal?: string | null;
}

/** "Vandaag", "Gisteren", or the day itself. */
function dayLabel(day: string): string {
  const now = today();
  if (day === now) return t('common.today');
  if (dayNumber(day, now) === 2) return t('common.yesterday');
  return new Date(`${day}T12:00:00Z`).toLocaleDateString(intlLocale(), {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
}

/**
 * The newest photos at the top of a share link (Mark): the last ones taken, newest first, as tiles like the
 * places row. What came in since your last visit carries a dot, and the row says how many that is. A tap opens
 * the photo.
 */
export function NewestPhotos({
  photos,
  since,
  thumb,
  onOpen,
}: {
  /** Oldest first, as the timeline has them. */
  photos: RailPhoto[];
  /** The newest photo you had seen before this visit (its takenAt), or null on a first visit. */
  since: string | null;
  thumb: (id: string) => string;
  onOpen: (id: string) => void;
}) {
  const railRef = useRef<HTMLDivElement>(null);
  const list = photos.slice(-24).reverse();
  const fresh = since ? photos.filter((p) => p.takenAt > since).length : 0;

  // Which ends still hide a tile, for the soft fade at the sides, as the places row.
  useLayoutEffect(() => {
    const rail = railRef.current;
    if (!rail) return;
    const ends = () => {
      rail.dataset.start = rail.scrollLeft > 4 ? 'hidden' : 'shown';
      rail.dataset.end = rail.scrollLeft + rail.clientWidth < rail.scrollWidth - 4 ? 'hidden' : 'shown';
    };
    ends();
    rail.addEventListener('scroll', ends, { passive: true });
    const ro = new ResizeObserver(ends);
    ro.observe(rail);
    return () => {
      rail.removeEventListener('scroll', ends);
      ro.disconnect();
    };
  }, [list.length]);

  if (list.length === 0) return null;
  return (
    <nav className="stop-jump share-newest" aria-label={t('share.newest.title')}>
      <h3 className="stop-jump-title">
        {t('share.newest.title')}
        {fresh > 0 && <span className="share-newest-count">{t('share.newest.fresh', { count: fresh })}</span>}
      </h3>
      <div className="stop-jump-rail" ref={railRef}>
        {list.map((p, i) => (
          <button
            key={p.id}
            type="button"
            className="stop-jump-tile has-photo"
            style={{ '--i': i } as CSSProperties}
            onClick={() => onOpen(p.id)}
          >
            <span className="stop-jump-photo">
              <img src={thumb(p.id)} alt="" loading="lazy" decoding="async" />
            </span>
            {since && p.takenAt > since && <span className="share-newest-dot" aria-label={t('share.newest.new')} />}
            <span className="stop-jump-label">
              <span className="stop-jump-name">{dayLabel(photoDay(p))}</span>
            </span>
          </button>
        ))}
      </div>
    </nav>
  );
}

/**
 * "Open in de app" in the top bar of a share link, on a phone only: the app follows the trip without an account.
 * On an iPhone without the app nothing opens, so after a moment a line says to install it first.
 */
export function OpenInApp({ slug }: { slug: string }) {
  const phone = typeof navigator === 'undefined' ? null : phoneOf(navigator.userAgent, navigator.maxTouchPoints);
  const [apk, setApk] = useState<string | null>(null);
  const [missing, setMissing] = useState(false);
  const [missingShown, missingClosing] = useExit(missing, 220);
  useEffect(() => {
    if (phone !== 'android') return;
    let gone = false;
    // The APK this server advertises, for a phone that does not have the app yet.
    fetch('/api/app/latest')
      .then((res) => (res.ok ? (res.json() as Promise<{ url: string | null }>) : null))
      .then((info) => {
        if (!gone && info?.url) setApk(info.url);
      })
      .catch(() => undefined);
    return () => {
      gone = true;
    };
  }, [phone]);
  useEffect(() => {
    if (!missing) return;
    const timer = window.setTimeout(() => setMissing(false), 4200);
    return () => window.clearTimeout(timer);
  }, [missing]);
  if (!phone) return null;
  const share = shareUrlOf(window.location.origin, slug);
  const href = phone === 'android' ? androidIntent(share, apk ?? window.location.href) : followLink(share);
  const onClick = () => {
    if (phone !== 'ios') return;
    // Still here after a moment: the app did not take over, so it is not installed.
    const started = Date.now();
    const check = () => {
      document.removeEventListener('visibilitychange', check);
      if (document.visibilityState === 'visible' && Date.now() - started < 2500) setMissing(true);
    };
    window.setTimeout(check, 1400);
    document.addEventListener('visibilitychange', () => document.removeEventListener('visibilitychange', check), { once: true });
  };
  return (
    <>
      <a className="share-open-app" href={href} onClick={onClick}>
        {t('share.app.open')}
        <Icon name="external" size={15} />
      </a>
      {missingShown && (
        <div className={`share-app-missing ${missingClosing ? 'closing' : ''}`} role="status">
          {t('share.app.missing')}
        </div>
      )}
    </>
  );
}

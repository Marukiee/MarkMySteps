import { useEffect, useMemo, useState } from 'react';
import { intlLocale, t } from '../i18n';
import { photoDay } from '../lib/photoDay';
import { fetchNow, type WeatherNow } from '../lib/weather';
import { androidIntent, followLink, phoneOf, shareUrlOf, type Phone } from '../lib/openInApp';
import { QrCode } from './QrCode';
import { Flag } from './Flag';
import { Icon } from './Icon';
import { useExit } from '../lib/useExit';
import { inSentence } from '../lib/nameLimits';
import { timeGap } from '../lib/timeGap';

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
  // How far that is from the visitor's own clock (Mark), left out when both say the same.
  const gap = weather ? timeGap(weather.utcOffsetSeconds, -new Date().getTimezoneOffset()) : null;
  return (
    <button type="button" className="share-now" onClick={onOpen} disabled={!onOpen}>
      {/* No breathing dot before it (Mark: too much like an AI design); the words say it. */}
      <span className="share-now-live">{t('share.now.label')}</span>
      <span className="share-now-place">
        <Flag code={place.flag} size={22} />
        <span className="share-now-name">{place.name}</span>
      </span>
      <span className="share-now-meta">
        <span>{t('share.now.day', { day, total })}</span>
        {clock && (
          <span>
            {t('share.now.clock', { time: clock })}
            {gap && ` (${t('share.now.gap', { count: gap.one ? 1 : 2, gap: gap.text })})`}
          </span>
        )}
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

/**
 * Under the map of a trip that is on (Mark): one button to the newest photos in the timeline, with the three
 * newest as small round photos at its start, instead of a second row of photos above the map.
 */
export function NewestButton({
  photos,
  thumb,
  onGo,
}: {
  /** Oldest first, as the timeline has them. */
  photos: RailPhoto[];
  thumb: (id: string) => string;
  /** To the newest photos in the timeline, with the day they were taken. */
  onGo: (day: string) => void;
}) {
  const newest = photos.slice(-3).reverse();
  if (newest.length === 0) return null;
  return (
    <button type="button" className="share-newest-button" onClick={() => onGo(photoDay(newest[0]!))}>
      <span className="share-newest-faces" aria-hidden="true">
        {newest.map((p) => (
          <img key={p.id} src={thumb(p.id)} alt="" loading="lazy" decoding="async" />
        ))}
      </span>
      <span className="share-newest-text">{t('share.newest.more')}</span>
      <Icon name="chevron-right" size={18} />
    </button>
  );
}

/**
 * "Open in de app" in the top bar of a share link: opens the sheet with the app (Mark), which knows the phone or asks
 * which one it is, offers the download, and opens the app for who has it already. On every device, a computer too.
 */
export function OpenInApp({ onOpen }: { onOpen: () => void }) {
  return (
    <button type="button" className="share-open-app" onClick={onOpen}>
      {t('share.app.open')}
      <Icon name="external" size={15} />
    </button>
  );
}

/** Set once the invite has shown itself, so it never comes by itself again for this visitor. */
const INVITE_KEY = 'mms.appInvite.seen';

/**
 * The app in one tap (Mark). Opened by "Open in de app", and once by itself on a phone after a visitor has looked
 * around a little (past the map, or twenty seconds). A phone is known from its browser; a computer is asked which
 * phone it is about and gets a code to scan. Android gets the newest APK straight away, an iPhone the public
 * TestFlight link (both from GET /app/install); "Open in de app" is there for who has it already. The download also
 * copies this share link, so the app fills in its server at sign-in and offers to follow the trip (it looks at the
 * clipboard the first time it opens).
 */
export function AppInvite({ slug, owner, open, onOpenChange }: { slug: string; owner: string | null; open: boolean; onOpenChange: (open: boolean) => void }) {
  const phone = useMemo(
    () => (typeof navigator === 'undefined' ? null : phoneOf(navigator.userAgent, navigator.maxTouchPoints)),
    [],
  );
  const [links, setLinks] = useState<{ android: string | null; iphone: string | null } | null>(null);
  // A computer starts on Android with the choice beside it, so the code is there the moment the sheet opens
  // instead of appearing after a tap (Mark: it came a beat late).
  const [chosen, setChosen] = useState<Phone>('android');
  const [missing, setMissing] = useState(false);
  const [shown, closing] = useExit(open, 220);
  const kind = phone ?? chosen;

  useEffect(() => {
    let gone = false;
    fetch('/api/app/install')
      .then((r) => (r.ok ? r.json() : null))
      .then((l: { android: string | null; iphone: string | null } | null) => {
        if (!gone && l) setLinks(l);
      })
      .catch(() => undefined);
    return () => {
      gone = true;
    };
  }, []);

  // Once by itself, on a phone that has a link to offer.
  const ownLink = phone === 'android' ? links?.android : phone === 'ios' ? links?.iphone : null;
  useEffect(() => {
    if (!ownLink) return;
    try {
      if (localStorage.getItem(INVITE_KEY)) return;
    } catch {
      return;
    }
    let done = false;
    const show = () => {
      if (done) return;
      done = true;
      onOpenChange(true);
      try {
        localStorage.setItem(INVITE_KEY, '1');
      } catch {
        // A private window: it may come again on the next visit, which is fine.
      }
    };
    const timer = window.setTimeout(show, 20000);
    // The body scrolls on a share link (see FastScroll), the window on some browsers.
    const onScroll = () => {
      if (Math.max(document.body.scrollTop, window.scrollY) > window.innerHeight * 1.2) show();
    };
    document.body.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => {
      window.clearTimeout(timer);
      document.body.removeEventListener('scroll', onScroll);
      window.removeEventListener('scroll', onScroll);
    };
  }, [ownLink]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (!open) setMissing(false);
  }, [open]);

  // Escape closes it, as any dialog (Mark).
  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onOpenChange(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onOpenChange]);

  if (!shown) return null;
  const share = shareUrlOf(window.location.origin, slug);
  const url = kind === 'android' ? links?.android : kind === 'ios' ? links?.iphone : null;
  const download = () => {
    // Copied first: the app offers to follow it when it opens. Refused or not, the download goes ahead.
    void navigator.clipboard?.writeText(share).catch(() => undefined);
    if (url) window.location.href = url;
  };
  const openApp = () => {
    if (phone === 'android') {
      // Opens the app, or downloads it when it is not there: then the copied link fills in the server (see download).
      void navigator.clipboard?.writeText(share).catch(() => undefined);
      window.location.href = androidIntent(share, links?.android ?? window.location.href);
      return;
    }
    window.location.href = followLink(share);
    // Still here after a moment: the app did not take over, so it is not on this iPhone yet.
    const started = Date.now();
    window.setTimeout(() => {
      if (document.visibilityState === 'visible' && Date.now() - started < 2500) setMissing(true);
    }, 1400);
  };
  return (
    <div className={`app-invite-scrim ${closing ? 'closing' : ''}`} onClick={() => onOpenChange(false)}>
      <div className="app-invite" role="dialog" aria-modal="true" aria-labelledby="app-invite-title" onClick={(e) => e.stopPropagation()}>
        <button type="button" className="app-invite-close" aria-label={t('share.invite.close')} onClick={() => onOpenChange(false)}>
          <Icon name="close" size={18} />
        </button>
        <span className="app-invite-mark" aria-hidden="true">
          <Icon name="bell" size={24} />
        </span>
        <h2 id="app-invite-title">{t('share.invite.title')}</h2>
        {/* Whose trips (Mark): the one who shares this one, and the others they may follow. */}
        <p>{owner ? t('share.invite.bodyHost', { name: inSentence(owner) }) : t('share.invite.body')}</p>
        {!phone && (
          // A computer: which phone is it about?
          <div className="app-invite-which" role="group" aria-label={t('share.invite.which')}>
            <span>{t('share.invite.which')}</span>
            <div>
              <button type="button" className={chosen === 'android' ? 'on' : ''} onClick={() => setChosen('android')}>
                Android
              </button>
              <button type="button" className={chosen === 'ios' ? 'on' : ''} onClick={() => setChosen('ios')}>
                iPhone
              </button>
            </div>
          </div>
        )}
        {!phone && (
          // Its room is kept while the links come in, so nothing moves when the code is drawn.
          <div className="app-invite-qr">
            <div className="app-invite-qr-box">{url && <QrCode value={url} label={t('share.invite.scan')} />}</div>
            <span>{t('share.invite.scan')}</span>
          </div>
        )}
        {phone && url && (
          <button type="button" className="app-invite-go" onClick={download}>
            {kind === 'android' ? t('share.invite.android') : t('share.invite.iphone')}
          </button>
        )}
        {phone && (
          <button type="button" className="app-invite-later" onClick={openApp}>
            {t('share.invite.openApp')}
          </button>
        )}
        {missing && <p className="app-invite-missing">{t('share.app.missing')}</p>}
      </div>
    </div>
  );
}

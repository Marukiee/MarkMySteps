import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { CSSProperties } from 'react';
import type { Trip, TripMember } from '../api/types';
import { formatDate, tripCoverBg } from '../lib/colors';
import { useCoverTone } from '../lib/coverTone';
import type { Fact } from '../lib/tripFacts';
import { tripGlyph, tripGlyphSize, tripGlyphStroke } from '../lib/tripGlyph';
import { t } from '../i18n';
import { Avatar } from './Avatar';
import { Icon } from './Icon';
import { SmartImage } from './SmartImage';
import './tripcover.css';

/**
 * The top of a trip page, as on the native apps: the cover photo as a card
 * with the name and dates over a soft gradient and the travellers' faces in
 * the corner, and right under it the figures as one connected row of tiles in
 * the cover's own tone.
 */
export function TripCover({
  trip,
  facts,
  onPeople,
  onKm,
}: {
  trip: Trip;
  /** The figures, or null while the page is still counting them. */
  facts: Fact[] | null;
  onPeople?: () => void;
  /** Tapping the kilometres opens the page of how far that would have been in a straight line. */
  onKm?: () => void;
}) {
  const coverId = trip.resolvedCoverId;
  // As the apps: the cover's tone, else the trip's own colour, else a calm tone of its own, so the figures
  // always lean to the trip instead of plain beige.
  const tone = useCoverTone(coverId) ?? trip.color ?? fallbackTone(trip.id);
  // Not a face on the cover until they joined.
  const people = trip.members.filter((m) => m.role !== 'GUEST' && !m.pending);
  return (
    <div className="td-cover-block">
      <div className={`td-cover ${coverId ? 'has-photo' : 'no-photo'}`}
        style={coverId ? undefined : { background: tripCoverBg(trip) }}
      >
        {coverId ? (
          <SmartImage
            candidates={[`/media/${coverId}/thumbnail`, `/media/${coverId}/thumbnail?size=thumbnail`]}
            className="td-cover-img"
            progressive
            eager
          />
        ) : (
          <span className="td-cover-glyph" aria-hidden="true">
            <Icon
              name={tripGlyph(trip.title)}
              size={tripGlyphSize(trip.title, 190)}
              strokeWidth={tripGlyphStroke(trip.title)}
            />
          </span>
        )}
        <span className="td-cover-shade" aria-hidden="true" />
        {people.length > 0 && (
          <Faces people={people} onClick={onPeople} />
        )}
        <div className="td-cover-text">
          <h1>{trip.title}</h1>
          <p>{t('common.dateRange', { from: formatDate(trip.startDate), to: formatDate(trip.endDate) })}</p>
        </div>
      </div>
      <FactTiles tripId={trip.id} facts={facts} tone={tone} onKm={onKm} />
    </div>
  );
}

/**
 * The same top for a share link: the cover card with the name and dates and the figures joined under it in the
 * cover's tone, so the page somebody was sent reads like the trip page in the app. A share link only knows its
 * pictures by address (its token rides along), and a visitor has no faces to open.
 */
export function SharedCover({
  shareKey,
  title,
  dates,
  coverSrc,
  tone,
  facts,
  onCoverReady,
}: {
  /** Names this share's remembered figures, as a trip id does in the app. */
  shareKey: string;
  title: string;
  dates: string | null;
  coverSrc: string | null;
  /** The cover's tone (worked out by the page, which wears it too), or null for a calm tone of its own. */
  tone: string | null;
  facts: Fact[] | null;
  /** The cover is loaded and decoded (or failed to load), so the page can show it in one go. */
  onCoverReady?: (src: string) => void;
}) {
  return (
    <div className="td-cover-block">
      <div className={`td-cover ${coverSrc ? 'has-photo' : 'no-photo'}`}>
        {coverSrc && (
          <img
            src={coverSrc}
            alt=""
            className="td-cover-img"
            decoding="async"
            fetchPriority="high"
            onLoad={(e) => {
              const src = coverSrc;
              void e.currentTarget
                .decode()
                .catch(() => undefined)
                .then(() => onCoverReady?.(src));
            }}
            onError={() => onCoverReady?.(coverSrc)}
          />
        )}
        <span className="td-cover-shade" aria-hidden="true" />
        <div className="td-cover-text">
          <h1>{title}</h1>
          {dates && <p>{dates}</p>}
        </div>
      </div>
      <FactTiles tripId={`share.${shareKey}`} facts={facts} tone={tone ?? fallbackTone(shareKey)} />
    </div>
  );
}

/** Two faces and then "+n"; three people show all three. */
function Faces({ people, onClick }: { people: TripMember[]; onClick?: () => void }) {
  const faces = people.slice(0, people.length <= 3 ? 3 : 2);
  const more = people.length - faces.length;
  return (
    <button
      type="button"
      className="td-cover-faces"
      onClick={onClick}
      disabled={!onClick}
      aria-label={t('trip.people')}
    >
      {faces.map((m) => (
        <span className="td-face" key={m.userId}>
          <Avatar userId={m.userId} displayName={m.user.displayName} hasAvatar={m.user.hasAvatar} size={32} />
        </span>
      ))}
      {more > 0 && <span className="td-face td-face-more">+{more}</span>}
    </button>
  );
}

/* ---- The figures ---- */

interface Shown {
  id: string;
  value: string | null;
  label: string;
  wide?: boolean;
}

const MEMORY = 'mms.tripFactTiles.';

function recall(tripId: string): Shown[] | null {
  try {
    const raw = localStorage.getItem(MEMORY + tripId);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Shown[];
    return Array.isArray(parsed) && parsed.length > 0 ? parsed : null;
  } catch {
    return null;
  }
}

/** The word under a figure on the cover: "reizigers" as in the apps, since "reisgenoten" does not fit a tile on a phone. */
function coverLabel(f: Fact): string {
  return f.id === 'travellers' ? f.shortLabel : f.label;
}

function keep(tripId: string, facts: Fact[]): void {
  try {
    localStorage.setItem(
      MEMORY + tripId,
      JSON.stringify(facts.map((f) => ({ id: f.id, value: f.value, label: coverLabel(f), wide: f.wide }))),
    );
  } catch {
    // Not kept: the next visit counts again, as it did before.
  }
}

/** The labels the tiles stand with before anything is known, values waiting. */
const GUESS: Shown[] = [
  { id: 'days', value: null, label: t('trip.facts.days', { count: 2 }) },
  { id: 'stops', value: null, label: t('trip.facts.stops') },
  { id: 'photos', value: null, label: t('trip.facts.photos', { count: 2 }) },
];

/** The page settles for this long before a number that changes rolls over. */
const SETTLE_MS = 900;
/** How long after opening a change of a figure still just takes its place, as the apps. */
const OPENING_MS = 4000;

function FactTiles({
  tripId,
  facts,
  tone,
  onKm,
}: {
  tripId: string;
  facts: Fact[] | null;
  tone: string | null;
  onKm?: () => void;
}) {
  // What this page counted last time stands from the first frame.
  const [memory] = useState(() => recall(tripId));
  const opened = useRef(performance.now());
  useEffect(() => {
    if (facts && facts.length > 0) keep(tripId, facts);
  }, [tripId, facts]);
  // While the page counts again (after a change in the planner), what it
  // showed a moment ago stays, rather than last visit's figures.
  const lastRef = useRef<Shown[] | null>(null);
  if (facts) lastRef.current = facts.map((f) => ({ id: f.id, value: f.value, label: coverLabel(f), wide: f.wide }));
  const list: Shown[] = lastRef.current ?? memory ?? GUESS;
  if (facts && facts.length === 0) return null;
  // A tile with a longer label (how far from home) is a bit wider, as days to go on the apps.
  const style = {
    ...(tone ? { '--td-tone': tone } : null),
    ...(list.some((f) => f.wide) ? { gridAutoColumns: list.map((f) => (f.wide ? 'minmax(0, 1.3fr)' : 'minmax(0, 1fr)')).join(' ') } : null),
  } as CSSProperties;
  const signature = list.map((f) => f.id).join(',');
  return (
    <div className={`td-facts ${tone ? 'toned' : ''}`} style={style} key={signature}>
      {list.map((f) => {
        const content = (
          <>
            <RollingNumber value={f.value} opened={opened.current} />
            <span className="td-fact-label">{f.label}</span>
          </>
        );
        // The kilometres open the page of the straight line; the other figures are only figures.
        return onKm && f.id === 'km' && f.value !== null ? (
          <button type="button" className="td-fact td-fact-tap" key={f.id} onClick={onKm}>
            {content}
          </button>
        ) : (
          <div className="td-fact" key={f.id}>
            {content}
          </div>
        );
      })}
    </div>
  );
}

/**
 * A number that changes while you look rolls to its new value: up for more,
 * down for less, 420 ms. Not straight after opening: it waits until the page
 * stands, about 900 ms in. Unknown is empty space of the number's own height.
 */
function RollingNumber({ value, opened }: { value: string | null; opened: number }) {
  const [shown, setShown] = useState(value);
  const [leaving, setLeaving] = useState<{ value: string; up: boolean; key: number } | null>(null);
  const shownRef = useRef(shown);
  shownRef.current = shown;
  const keyRef = useRef(0);

  useLayoutEffect(() => {
    if (value === shownRef.current) return;
    if (value === null || shownRef.current === null) {
      // The first number to arrive simply stands there.
      if (value !== null) setShown(value);
      return;
    }
    // While the page opens, what it finds out simply takes its place, no roll (Mark: the figures stand there);
    // only a change once the page has been open a while rolls, so you see it change.
    if (performance.now() - opened < OPENING_MS) {
      setShown(value);
      return;
    }
    const wait = Math.max(0, SETTLE_MS - (performance.now() - opened));
    const timer = window.setTimeout(() => {
      const before = shownRef.current;
      if (before === null || before === value) return;
      keyRef.current += 1;
      setLeaving({ value: before, up: numeric(value) > numeric(before), key: keyRef.current });
      setShown(value);
    }, wait);
    return () => window.clearTimeout(timer);
  }, [value, opened]);

  useEffect(() => {
    if (!leaving) return;
    const timer = window.setTimeout(() => setLeaving(null), 440);
    return () => window.clearTimeout(timer);
  }, [leaving]);

  const dir = leaving ? (leaving.up ? 'up' : 'down') : '';
  return (
    <span className={`td-fact-value ${dir}`}>
      {/* Holds the height (and the width of the longer of the two). */}
      <span className="td-fact-sizer" aria-hidden="true">{shown ?? '0'}</span>
      {shown !== null && (
        <span className={`td-fact-num ${leaving ? 'entering' : ''}`} key={`n${leaving?.key ?? 0}`}>
          {shown}
        </span>
      )}
      {leaving && (
        <span className="td-fact-num leaving" key={`o${leaving.key}`} aria-hidden="true">
          {leaving.value}
        </span>
      )}
    </span>
  );
}

function numeric(value: string): number {
  return Number(value.replace(/[^\d]/g, '')) || 0;
}

function fallbackTone(id: string): string {
  let hash = 0;
  for (const char of id) hash = (hash * 33 + char.charCodeAt(0)) >>> 0;
  return `hsl(${hash % 360} 45% 62%)`;
}

import { CSSProperties, ReactNode, useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { haversineKm, STOP_NEAR_KM } from '../lib/arc';
import { t } from '../i18n';
import './stopjump.css';
import { photoDay } from '../lib/photoDay';

export interface JumpStop {
  name: string;
  countryCode: string | null;
  latitude?: number | null;
  longitude?: number | null;
  arrivalDate: string;
  departureDate: string;
  /** Set on a day trip, which hangs off a stop rather than being one. */
  parentStopId?: string | null;
  /** The photo the trip's organiser picked as this stop's face, if any. */
  coverMediaId?: string | null;
}

/** Enough of a photo to place it in time and space. */
export interface JumpPhoto {
  id: string;
  takenAt: string;
  takenAtLocal?: string | null;
  latitude?: number | null;
  longitude?: number | null;
}

/** Route legs are not places you were; they are the line in between. */
/** Where each row of places was scrolled to, for as long as the app is open. */
const railMemory = new Map<string, number>();

const LEG_NAMES = new Set(['Heenreis', 'Terugreis', 'Heenvlucht', 'Terugvlucht']);

interface Target {
  name: string;
  day: string;
  /** A photo from that place, as the face of the tile. */
  photoId: string | null;
  /**
   * The photo to land on, when one of them was actually taken there.
   *
   * A day trip shares its day with the stop it hangs off, and often with a
   * second day trip: three places, one date, one day section. Landing at the
   * top of that section puts you at the waterfalls you saw in the morning
   * when you asked for the natural bridge you saw after it.
   */
  anchorId: string | null;
}

/**
 * The photo that shows this place, out of everything taken while you were
 * there.
 *
 * Time alone was picking the wrong one. On a travel day you photograph the
 * morning in the town you are leaving and arrive somewhere else after lunch,
 * and the first photo of that day — the one the second stop's tile was
 * wearing — is a picture of the first stop. So position decides where it can:
 * of the photos taken during the stop, the earliest one taken near it. Only
 * when nothing has coordinates does the clock get the last word.
 */
/** A photo this close to a place was taken at it (as the apps' Places). */
const AT_KM = 8;

/**
 * The photo a place's tile wears, chosen by where the photos were taken, as
 * the apps do: every located photo belongs to the NEAREST place (stop or day
 * trip), so two places close together (Granada and Monachil, 8 km apart) each
 * show their own photo instead of both the first one within reach. Of a
 * place's own photos the one closest to its heart wins, taken at it (8 km)
 * before its surroundings.
 */
export function bestFace(stop: JumpStop, stops: JumpStop[], media: JumpPhoto[]): string | null {
  if (stop.latitude == null || stop.longitude == null) return null;
  const places = stops.filter((s) => s.latitude != null && s.longitude != null && !LEG_NAMES.has(s.name));
  const mine: { id: string; km: number }[] = [];
  for (const m of media) {
    if (m.latitude == null || m.longitude == null) continue;
    const at: [number, number] = [m.longitude, m.latitude];
    let nearest: JumpStop | null = null;
    let best = Infinity;
    for (const s of places) {
      const d = haversineKm(at, [s.longitude!, s.latitude!]);
      if (d < best) {
        best = d;
        nearest = s;
      }
    }
    if (nearest && nearest.name === stop.name && best <= STOP_NEAR_KM) mine.push({ id: m.id, km: best });
  }
  const taken = mine.filter((m) => m.km <= AT_KM);
  const pool = taken.length > 0 ? taken : mine;
  if (pool.length === 0) return null;
  return pool.reduce((a, b) => (b.km < a.km ? b : a)).id;
}

function faceOf(
  stop: JumpStop,
  media: JumpPhoto[],
  from: string,
  to: string,
  day: string,
): { id: string; near: boolean } | null {
  const inRange = media.filter((m) => {
    const taken = photoDay(m);
    return taken >= from && taken <= to;
  });
  if (stop.latitude != null && stop.longitude != null) {
    const here: [number, number] = [stop.longitude, stop.latitude];
    const located = inRange
      .filter((m) => m.latitude != null && m.longitude != null)
      .map((m) => ({ item: m, km: haversineKm([m.longitude!, m.latitude!], here) }));
    // Taken there: the first one, so the tile shows the place as you found it.
    const near = located.find((m) => m.km <= STOP_NEAR_KM);
    if (near) return { id: near.item.id, near: true };
    // Nothing was taken there, but something has coordinates: the nearest of
    // those still beats the earliest, which on a travel day is a picture of
    // the town you left that morning.
    if (located.length > 0) {
      const closest = located.reduce((a, b) => (b.km < a.km ? b : a));
      return { id: closest.item.id, near: false };
    }
  }
  const any = inRange[0] ?? media.find((m) => photoDay(m) === day);
  return any ? { id: any.id, near: false } : null;
}

/**
 * The trip's places as a row of small photo tiles, each one a jump into the
 * timeline.
 *
 * A trip of three months is a hundred day sections deep, and "where are the
 * photos of Lissabon" was a question you answered by scrolling until you
 * recognised something. The stops are already known — this puts them at the
 * top of the list, each one wearing a picture taken there, and takes you to
 * the first day of the one you tap.
 *
 * Days that are not on screen (a day filter is on, or that stop has no photos)
 * have nothing to jump to, so their stop is left out rather than offered and
 * then doing nothing.
 */
export function StopJump({
  stops,
  days,
  media = [],
  renderThumb,
}: {
  stops: JumpStop[];
  days: string[];
  /** Enough of the trip's photos to pick a face for each tile. */
  media?: JumpPhoto[];
  /**
   * How this page loads a thumbnail: authenticated in the app, plain on a link.
   *
   * `onMissing` is called when that picture cannot be produced, which on this
   * rail means the chosen cover was deleted in Immich. The tile then falls
   * back to a photo taken at the place, the same one it would have picked if
   * nobody had chosen a cover at all.
   */
  renderThumb?: (mediaId: string, onMissing: () => void) => ReactNode;
}) {
  /** Chosen covers that turned out not to resolve to a picture any more. */
  const [gone, setGone] = useState<ReadonlySet<string>>(() => new Set());
  const railRef = useRef<HTMLDivElement>(null);
  /** Which ends of the rail are hiding a tile; drives the fade mask in CSS. */
  const markGone = useCallback((id: string) => {
    setGone((before) => (before.has(id) ? before : new Set(before).add(id)));
  }, []);

  const targets = useMemo<Target[]>(() => {
    const sorted = [...days].sort();
    const out: Target[] = [];
    for (const stop of stops) {
      if (LEG_NAMES.has(stop.name)) continue;
      const from = stop.arrivalDate.slice(0, 10);
      const to = stop.departureDate.slice(0, 10);
      const day = sorted.find((d) => d >= from && d <= to);
      if (!day) continue;
      // The same city twice in a row (a stop split over two entries) is one
      // pill, not two that land on the spot.
      if (out.some((item) => item.day === day && item.name === stop.name)) continue;
      // The organiser's own choice first, otherwise a photo taken there. A
      // choice that no longer loads counts as no choice.
      const cover = stop.coverMediaId && !gone.has(stop.coverMediaId) ? stop.coverMediaId : null;
      const face = faceOf(stop, media, from, to, day);
      // The tile's picture by location (bestFace); the date-based face stays the place to land on.
      const best = bestFace(stop, stops, media);
      // A day trip is not a stop on the route, and putting every one of them
      // on the rail doubled its length on a trip that made a lot of them. It
      // earns its tile by having something to show: a photo actually taken
      // there, not merely one taken on the day you went.
      if (stop.parentStopId && !cover && !face?.near) continue;
      out.push({
        name: stop.name,
        day,
        photoId: cover ?? best ?? face?.id ?? null,
        // Taken there beats chosen for it: `faceOf` hands back the earliest
        // photo within reach of the stop, which is the moment you arrived.
        anchorId: face?.near ? face.id : cover,
      });
    }
    return out.sort((a, b) => a.day.localeCompare(b.day));
  }, [stops, days, media, gone]);

  /*
   * The row keeps where you had scrolled it to. Back from a photo, the
   * settings or another page, the places you were looking at are still in
   * view instead of the row starting over at the first one. No fade at the
   * ends: the row runs to the edge of the screen and a cut tile says "more".
   */
  const memoryKey = targets.map((x) => `${x.day}:${x.name}`).join('|');
  useLayoutEffect(() => {
    const rail = railRef.current;
    if (!rail) return;
    const saved = railMemory.get(memoryKey);
    if (saved) rail.scrollLeft = saved;
    // Which ends still hide a tile, for the soft fade at the sides (share link on a wide window).
    const ends = () => {
      rail.dataset.start = rail.scrollLeft > 4 ? 'hidden' : 'shown';
      rail.dataset.end = rail.scrollLeft + rail.clientWidth < rail.scrollWidth - 4 ? 'hidden' : 'shown';
    };
    ends();
    const onScroll = () => {
      railMemory.set(memoryKey, rail.scrollLeft);
      ends();
    };
    rail.addEventListener('scroll', onScroll, { passive: true });
    const ro = new ResizeObserver(ends);
    ro.observe(rail);
    return () => {
      rail.removeEventListener('scroll', onScroll);
      ro.disconnect();
    };
  }, [memoryKey, targets.length >= 2]);

  // One tile is not a shortcut, it is a label for the thing you are looking at.
  if (targets.length < 2) return null;

  return (
    <nav className="stop-jump" aria-label={t('trip.stopJump.label')}>
      {/* A row of photographs with no word over it reads as the top of the
          timeline rather than as a way into it. */}
      <h3 className="stop-jump-title">{t('trip.stopJump.title')}</h3>
      <div className="stop-jump-rail" ref={railRef}>
        {targets.map((target, i) => (
          <button
            key={`${target.day}-${target.name}`}
            type="button"
            className={`stop-jump-tile ${target.photoId ? 'has-photo' : ''}`}
            style={{ '--i': i } as CSSProperties}
            // The first place of a day lands on the day itself, its heading
            // just under the map; a second place on the same day (a day trip)
            // lands on its own photo further down that day.
            onClick={() =>
              jumpToDay(
                target.day,
                targets.findIndex((x) => x.day === target.day) === i ? null : target.anchorId,
              )
            }
          >
            {target.photoId && renderThumb && (
              <span className="stop-jump-photo">
                {renderThumb(target.photoId, () => markGone(target.photoId!))}
              </span>
            )}
            {/* No flag in front of the name any more: on a tile this size it
                was taking the room the name needed, and the name is the thing
                you are reading. */}
            <span className="stop-jump-label">
              <span className="stop-jump-name">{target.name}</span>
            </span>
          </button>
        ))}
      </div>
    </nav>
  );
}

/**
 * Where a jump to one stop lands: the first day with photos while you were
 * there, and the photo taken at the place itself when there is one. The same
 * choice the tiles above make, for a stop asked for from outside the trip (a
 * place on somebody's list of places).
 *
 * A stop without a photo of its own days lands on the nearest day after it
 * that has one, or the last one before it: the neighbourhood is still right.
 */
export function stopLanding(
  stop: JumpStop,
  days: string[],
  media: JumpPhoto[],
): { day: string; anchorId: string | null } | null {
  const sorted = [...days].sort();
  const from = stop.arrivalDate.slice(0, 10);
  const to = stop.departureDate.slice(0, 10);
  const inside = sorted.find((d) => d >= from && d <= to);
  const day = inside ?? sorted.find((d) => d > to) ?? [...sorted].reverse().find((d) => d < from);
  if (!day) return null;
  if (!inside) return { day, anchorId: null };
  const face = faceOf(stop, media, from, to, day);
  return { day, anchorId: face?.near ? face.id : stop.coverMediaId ?? null };
}

/**
 * Puts a day, or one photo of it, at the top of whatever is doing the
 * scrolling.
 *
 * Where that lands is CSS's business (`scroll-margin-top` on the section): on a
 * phone the map is pinned over the top of the list, and a day scrolled to the
 * literal top of the page arrives behind it. A photo is measured against its
 * own day for that, since the margin belongs to the section.
 *
 * `photoId` is for the places that share a date: two day trips off the same
 * stop are three tiles landing on one day section, and the top of it is only
 * the right answer for the first of them.
 */
export function jumpToDay(day: string, photoId?: string | null) {
  const section = document.querySelector<HTMLElement>(`.timeline-day[data-day="${day}"]`);
  // Not on screen (a day filter is on, or the grid has not laid it out yet):
  // the day it belongs to is still the right neighbourhood.
  const photo = photoId
    ? document.querySelector<HTMLElement>(`[data-media-id="${photoId}"]`)
    : null;
  const el = photo ?? section;
  if (!el) return;
  // The grip is for aiming by hand; it has no part in a jump it did not make.
  window.dispatchEvent(new Event('mms:fastscroll-hide'));
  // Where the section wants to land, in the scroller's own coordinates.
  const measured = photo?.closest<HTMLElement>('.timeline-day') ?? section ?? el;
  const margin = Number.parseFloat(getComputedStyle(measured).scrollMarginTop) || 0;
  const box = el.getBoundingClientRect();
  const scroller = scrollParent(el);
  if (scroller) {
    const top = box.top - scroller.getBoundingClientRect().top + scroller.scrollTop - margin;
    scroller.scrollTo({ top, behavior: 'smooth' });
    settle(scroller, el, margin, 3);
    return;
  }
  /*
   * The page itself is the scroller. Not scrollIntoView: on a share link the
   * body is the scrolling box (`overflow-x: hidden` computes its overflow-y to
   * `auto`), the document element is not, and the jump from the "new photos"
   * notice landed nowhere at all. Both are told where to go — only one of them
   * is really scrolling, and the other is already at zero.
   */
  const top = box.top + document.body.scrollTop + (document.scrollingElement?.scrollTop ?? 0) - margin;
  document.body.scrollTo({ top, behavior: 'smooth' });
  document.scrollingElement?.scrollTo({ top, behavior: 'smooth' });
}

/**
 * Where a day should come to rest: just under the map pinned over the top of
 * the list (on a phone), or the top of the scroller beside it (desktop).
 */
function landingLine(scroller: HTMLElement, el: HTMLElement, margin: number): number {
  const top = scroller.getBoundingClientRect().top;
  const map = document.querySelector<HTMLElement>('.trip-map-panel');
  if (!map) return top + margin;
  const m = map.getBoundingClientRect();
  const e = el.getBoundingClientRect();
  const over = m.left < e.right && m.right > e.left && m.top <= top + 1 && m.bottom > top;
  return over ? m.bottom + 12 : top + margin;
}

/**
 * Checks where the jump really ended and finishes it.
 * Beside the map (desktop) the photos above can still take their height
 * while the page scrolls, so there too it is checked against the CSS scroll
 * margin and finished. The map over the list
 * folds while the page scrolls, so the first aim was taken against a map of
 * another height; a pass or two more puts the day exactly under it.
 */
function settle(scroller: HTMLElement, el: HTMLElement, margin: number, passes: number): void {
  if (passes <= 0) return;
  let timer = 0;
  const check = () => {
    scroller.removeEventListener('scrollend', check);
    window.clearTimeout(timer);
    const off = el.getBoundingClientRect().top - landingLine(scroller, el, margin);
    if (Math.abs(off) < 3) return;
    scroller.scrollTo({ top: scroller.scrollTop + off, behavior: 'smooth' });
    settle(scroller, el, margin, passes - 1);
  };
  scroller.addEventListener('scrollend', check, { once: true });
  // Not every browser sends scrollend; a smooth scroll is done well within this.
  timer = window.setTimeout(check, 900);
}

/** The nearest ancestor that is actually scrolling, or nothing for the page. */
function scrollParent(el: HTMLElement): HTMLElement | null {
  for (let node = el.parentElement; node; node = node.parentElement) {
    if (node === document.body || node === document.documentElement) break;
    const overflow = getComputedStyle(node).overflowY;
    const scrolls = overflow === 'auto' || overflow === 'scroll' || overflow === 'overlay';
    if (scrolls && node.scrollHeight > node.clientHeight + 4) return node;
  }
  return null;
}

import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { t, intlLocale } from '../i18n';
import { useExit } from '../lib/useExit';
import { Icon } from './Icon';
import './fastscroll.css';

/** A window wide enough, used with a mouse, for the date itself to be the grip by the scroll bar. */
const WIDE = '(min-width: 900px) and (pointer: fine)';

/** Below this the list is short enough to scroll by hand. */
const MIN_RATIO = 2.5;
/** How long the grip stays visible after the last movement. */
const IDLE_MS = 1500;
/** Diameter of the grip; its travel is the track minus its own height. */
const SIZE = 46;

/**
 * A grip you can throw down a long list with, the way a photo library does.
 *
 * A trip of three months is a very long timeline, and getting to "somewhere in
 * the middle of August" by flicking takes a dozen throws. Dragging the grip
 * moves the whole list at once, and the bubble beside it says which day you
 * are passing, so you can aim rather than scroll and check.
 *
 * Nothing about its position goes through React: the node is moved directly,
 * once per frame. A component that re-rendered on every scroll event was the
 * thing making the list stutter it was supposed to be helping with.
 */
export function FastScroll({
  page,
  side,
  topOffset,
  armed,
}: {
  /** The page itself, which scrolls on a phone. */
  page?: React.RefObject<HTMLElement | null>;
  /** The side column, which scrolls on a wide window. */
  side?: React.RefObject<HTMLElement | null>;
  /**
   * How much of the top of the screen something else is covering, in pixels.
   *
   * Asked for, rather than measured: the trip page pins a map across the top
   * that shrinks as you scroll, and reading its box mid-scroll forces the
   * browser to lay the page out again in the same frame that just resized it
   * — which was the stutter this grip was supposed to be curing.
   */
  topOffset?: () => number;
  /**
   * Whether the grip may show itself at all at this moment.
   *
   * The trip page pins a map across the top that folds away as you scroll, and
   * the grip's track is measured from the bottom of that map. While the map is
   * still folding, that line is moving under the grip, so it rode the map up
   * and down instead of the list. It stays away until the map has settled, and
   * goes again as soon as scrolling back up starts unfolding it.
   *
   * A function rather than a prop value: this is read on every scroll, and a
   * component that re-rendered for it would undo the point of the grip.
   */
  armed?: () => boolean;
}) {
  const [awake, setAwake] = useState(false);
  const [visible, closing] = useExit(awake, 220);
  const [dragging, setDragging] = useState(false);
  const [label, setLabel] = useState<Mark | null>(null);
  // A wide window with a mouse: no round grip, the date itself stands by the scroll bar and is what you drag (Mark).
  const [wide, setWide] = useState(() => typeof window !== 'undefined' && window.matchMedia(WIDE).matches);
  const wideRef = useRef(wide);
  wideRef.current = wide;
  const daysAt = useRef(0);

  const gripRef = useRef<HTMLDivElement>(null);
  const scrollerRef = useRef<HTMLElement | null>(null);
  /** Read every frame; kept in a ref so the effect never restarts for it. */
  const offsetRef = useRef(topOffset);
  offsetRef.current = topOffset;
  /** The last right offset written, so the style is only touched on a change. */
  const rightRef = useRef(-1);
  const trackRef = useRef({ top: 0, height: 1, right: 8 });
  const fractionRef = useRef(0);
  const draggingRef = useRef(false);
  const idleTimer = useRef(0);
  const frameRef = useRef(0);
  const pendingY = useRef<number | null>(null);
  /** Where on the grip the finger took hold, so the grip moves with it instead of jumping to put its top there. */
  const grabRef = useRef(0);
  const marksRef = useRef<Mark[]>([]);
  const labelRef = useRef<string>('');
  const measuredAt = useRef(0);
  const settleTimer = useRef(0);
  /** Until this moment the grip stays away, whatever the list is doing. */
  const mutedUntil = useRef(0);
  /** Read every frame; kept in a ref so the effect never restarts for it. */
  const armedRef = useRef(armed);
  armedRef.current = armed;

  /** The scroller that is doing the scrolling at this window size. */
  const pick = useCallback((): HTMLElement | null => {
    for (const ref of [side, page]) {
      const el = ref?.current;
      if (el && el.scrollHeight > el.clientHeight + 40) return el;
    }
    // A share link has no scrolling box of its own. `overflow-x: hidden` on the
    // body computes its overflow-y to `auto`, which makes the BODY the scroller
    // — not the viewport, and not the scrolling element — so it is asked first.
    for (const el of [document.body, document.scrollingElement as HTMLElement | null]) {
      if (el && el.scrollHeight > el.clientHeight + 40) return el;
    }
    return null;
  }, [page, side]);

  /**
   * Where the grip may travel.
   *
   * Read from the layout, so it costs a reflow: done when the window changes
   * and when the map above it has moved, never on every frame of a scroll.
   */
  const measureTrack = useCallback((el: HTMLElement) => {
    // The root element's box is as tall as the document and starts above the
    // window; what the grip may travel is the window.
    const rect = isRoot(el)
      ? { top: 0, bottom: window.innerHeight, right: el.clientWidth }
      : el.getBoundingClientRect();
    let top = Math.max(rect.top, 0);
    // Whatever is pinned across the top of the screen (the trip page's map),
    // as a number the page hands over rather than a box read back off it.
    const covered = offsetRef.current?.() ?? 0;
    if (covered > top) top = covered;
    top += 12;
    const bottom = Math.min(rect.bottom, window.innerHeight) - 96;
    // Right against the scroll bar where there is one (a mouse), instead of a gutter's width over the photos
    // beside it (Mark); 8 px from the edge where the bar only shows while scrolling (a phone).
    const bar = isRoot(el) ? window.innerWidth - document.documentElement.clientWidth : el.offsetWidth - el.clientWidth;
    trackRef.current = {
      top,
      height: Math.max(80, bottom - top),
      right: window.innerWidth - rect.right + (bar > 0 ? bar + 2 : 8),
    };
  }, []);

  /**
   * Moves the node itself; React is not involved in where the grip sits.
   *
   * A transform rather than `top`: the browser can hand a transform straight to
   * the compositor, while writing `top` on every frame of a scroll relaid the
   * element out each time — which is what made the grip lag behind the list it
   * was riding.
   */
  const paint = useCallback(() => {
    const grip = gripRef.current;
    const track = trackRef.current;
    if (!grip) return;
    if (track.right !== rightRef.current) {
      rightRef.current = track.right;
      grip.style.right = `${track.right}px`;
    }
    const y = track.top + fractionRef.current * (track.height - SIZE);
    grip.style.transform = `translate3d(0, ${Math.round(y)}px, 0)`;
  }, []);

  const wake = useCallback(() => {
    if (performance.now() < mutedUntil.current) return;
    if (armedRef.current?.() === false) return;
    setAwake(true);
    window.clearTimeout(idleTimer.current);
    idleTimer.current = window.setTimeout(() => {
      if (!draggingRef.current) setAwake(false);
    }, IDLE_MS);
  }, []);

  useEffect(() => {
    const el = pick();
    scrollerRef.current = el;
    if (el) {
      measureTrack(el);
      fractionRef.current = fractionOf(el);
      paint();
    }

    const onScroll = () => {
      // While a finger is on the grip it writes its own position; the scroll
      // it causes must not fight it.
      if (draggingRef.current) return;
      if (frameRef.current) return;
      frameRef.current = requestAnimationFrame(() => {
        frameRef.current = 0;
        const scroller = scrollerRef.current ?? pick();
        if (!scroller) return;
        scrollerRef.current = scroller;
        // Whatever is pinned above the list is still moving: the grip has no
        // stable track to sit on, so it does not sit on one.
        if (armedRef.current?.() === false) {
          setAwake(false);
          return;
        }
        if (scroller.scrollHeight < scroller.clientHeight * MIN_RATIO) {
          setAwake(false);
          return;
        }
        // The map above the list shrinks as the page scrolls, so the top of
        // the track moves with it. Read a few times a second rather than every
        // frame: the same frame has just written that map's height, and asking
        // for its box straight afterwards forces the browser to lay the page
        // out again mid-scroll — which is the stutter itself.
        const now = performance.now();
        if (now - measuredAt.current > 150) {
          measuredAt.current = now;
          measureTrack(scroller);
        }
        fractionRef.current = fractionOf(scroller);
        paint();
        if (wideRef.current) showDayAt(scroller);
        wake();

        // And once more when the scrolling stops. The map above the list grows
        // back as you return to the top, and a track measured mid-flight left
        // the grip sitting on the map — which is exactly where it does not
        // belong, since the map is not the list.
        window.clearTimeout(settleTimer.current);
        settleTimer.current = window.setTimeout(() => {
          const el = scrollerRef.current;
          if (!el) return;
          measuredAt.current = performance.now();
          measureTrack(el);
          fractionRef.current = fractionOf(el);
          paint();
        }, 220);
      });
    };

    const onResize = () => {
      const scroller = pick();
      scrollerRef.current = scroller;
      if (scroller) {
        measureTrack(scroller);
        paint();
      }
    };

    // Somebody else is taking the list somewhere (the back-to-top button):
    // the grip has no part in that and stands down until it has landed.
    const onHide = () => {
      mutedUntil.current = performance.now() + 1400;
      window.clearTimeout(idleTimer.current);
      setAwake(false);
    };

    const nodes = [page?.current, side?.current, document.body].filter(
      (n): n is HTMLElement => !!n,
    );
    for (const node of nodes) node.addEventListener('scroll', onScroll, { passive: true });
    // The document's own scroll is reported at the window, never at the element
    // that scrolled — so a page without a scrolling box of its own (a share
    // link) is listened to here.
    window.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('resize', onResize);
    window.addEventListener('mms:fastscroll-hide', onHide);
    return () => {
      for (const node of nodes) node.removeEventListener('scroll', onScroll);
      window.removeEventListener('scroll', onScroll);
      window.removeEventListener('resize', onResize);
      window.removeEventListener('mms:fastscroll-hide', onHide);
      window.clearTimeout(idleTimer.current);
      window.clearTimeout(settleTimer.current);
      if (frameRef.current) cancelAnimationFrame(frameRef.current);
    };
  }, [measureTrack, page, paint, pick, side, wake]);

  // The grip is only in the document once it is awake, so its first position
  // has to be written the moment it appears — before the browser paints, or it
  // flashes in the corner on its way to where it belongs.
  useLayoutEffect(() => {
    if (visible) paint();
  }, [visible, paint]);

  useEffect(() => {
    const query = window.matchMedia(WIDE);
    const change = () => setWide(query.matches);
    query.addEventListener('change', change);
    return () => query.removeEventListener('change', change);
  }, []);

  /**
   * Where each day of the list begins, measured once when a drag starts.
   *
   * Asking the DOM for every day heading on each move — a query plus a layout
   * read per pointer event — is what made the grip feel like it was running at
   * half speed. The list does not change while you are dragging it.
   */
  const measureDays = useCallback((el: HTMLElement) => {
    const nodes = document.querySelectorAll<HTMLElement>('[data-day]');
    // Measured against the scroller's own box rather than the offset chain: a
    // day section's offsetParent is whatever happens to be positioned above it,
    // which is not the same element on a share link as it is in the app.
    const top = isRoot(el) ? 0 : el.getBoundingClientRect().top;
    marksRef.current = [...nodes].map((node) => ({
      day: node.dataset.day ?? '',
      place: node.dataset.place || null,
      at: node.getBoundingClientRect().top - top + el.scrollTop,
    }));
  }, []);

  const dayAt = useCallback((scrollTop: number): Mark | null => {
    const marks = marksRef.current;
    if (marks.length === 0) return null;
    let current = marks[0]!;
    for (const mark of marks) {
      if (mark.at <= scrollTop + 120) current = mark;
      else break;
    }
    return current;
  }, []);

  /** Wide: the day at the top of the screen in the date by the scroll bar, its sections read again now and then. */
  const showDayAt = useCallback(
    (el: HTMLElement) => {
      const now = performance.now();
      if (marksRef.current.length === 0 || now - daysAt.current > 2000) {
        daysAt.current = now;
        measureDays(el);
      }
      const mark = dayAt(el.scrollTop);
      const key = mark ? `${mark.day}|${mark.place ?? ''}` : '';
      if (key !== labelRef.current) {
        labelRef.current = key;
        setLabel(mark);
      }
    },
    [dayAt, measureDays],
  );

  /** Follows the finger: one scroll write and one style write per frame. */
  const moveTo = useCallback(
    (clientY: number) => {
      pendingY.current = clientY;
      if (frameRef.current) return;
      frameRef.current = requestAnimationFrame(() => {
        frameRef.current = 0;
        const y = pendingY.current;
        const el = scrollerRef.current;
        if (y === null || !el) return;
        const track = trackRef.current;
        const f = Math.min(1, Math.max(0, (y - grabRef.current - track.top) / (track.height - SIZE)));
        el.scrollTop = f * (el.scrollHeight - el.clientHeight);
        fractionRef.current = f;
        paint();
        const mark = dayAt(el.scrollTop);
        const key = mark ? `${mark.day}|${mark.place ?? ''}` : '';
        if (key !== labelRef.current) {
          labelRef.current = key;
          setLabel(mark);
        }
      });
    },
    [dayAt, paint],
  );

  if (!visible) return null;

  const hold = {
    onPointerDown: (e: React.PointerEvent<HTMLElement>) => {
      e.currentTarget.setPointerCapture(e.pointerId);
      draggingRef.current = true;
      setDragging(true);
      setAwake(true);
      window.clearTimeout(idleTimer.current);
      const el = scrollerRef.current ?? pick();
      if (el) {
        scrollerRef.current = el;
        measuredAt.current = performance.now();
        measureTrack(el);
        measureDays(el);
        daysAt.current = performance.now();
      }
      // Hold it where the finger is: a tap leaves the list where it was (Mark: every tap jumped it down a bit),
      // and a drag moves it by as much as the finger moves.
      const track = trackRef.current;
      grabRef.current = e.clientY - (track.top + fractionRef.current * (track.height - SIZE));
    },
    onPointerMove: (e: React.PointerEvent<HTMLElement>) => {
      if (!draggingRef.current) return;
      e.preventDefault();
      moveTo(e.clientY);
    },
    onPointerUp: (e: React.PointerEvent<HTMLElement>) => {
      e.currentTarget.releasePointerCapture(e.pointerId);
      draggingRef.current = false;
      setDragging(false);
      if (!wideRef.current) {
        setLabel(null);
        labelRef.current = '';
      }
      wake();
    },
    onPointerCancel: () => {
      draggingRef.current = false;
      setDragging(false);
      if (!wideRef.current) {
        setLabel(null);
        labelRef.current = '';
      }
      wake();
    },
  };

  if (wide) {
    // The date itself, small, by the scroll bar: where you are in the trip at a glance, and what you drag.
    const day = label ? formatDay(label.day) : null;
    return (
      <div ref={gripRef} className="fast-scroll wide">
        <div className={`fast-scroll-body ${dragging ? 'dragging' : ''} ${closing ? 'closing' : ''}`}>
          <button type="button" className="fast-scroll-chip" aria-label={t('trip.fastScroll.label')} {...hold}>
            <span className="fast-scroll-date">{day ?? '\u00a0'}</span>
            {label?.place && <span className="fast-scroll-place">{label.place}</span>}
          </button>
        </div>
      </div>
    );
  }

  return (
    <div ref={gripRef} className="fast-scroll">
      <div className={`fast-scroll-body ${dragging ? 'dragging' : ''} ${closing ? 'closing' : ''}`}>
      {dragging && label && formatDay(label.day) && (
        <span className="fast-scroll-label">
          <span className="fast-scroll-date">{formatDay(label.day)}</span>
          {/* The date on its own is a number in a month; the city is the thing
              you are actually looking for. */}
          {label.place && <span className="fast-scroll-place">{label.place}</span>}
        </span>
      )}
      <button type="button" className="fast-scroll-grip" aria-label={t('trip.fastScroll.label')} {...hold}>
        <Icon name="chevron-up" size={15} />
        <Icon name="chevron-down" size={15} />
      </button>
      </div>
    </div>
  );
}

/** One day section of the list: where it starts, and what it is called. */
interface Mark {
  day: string;
  place: string | null;
  at: number;
}

/** Whether this "element" is the page itself rather than a box on it. */
function isRoot(el: HTMLElement): boolean {
  return el === document.scrollingElement || el === document.documentElement;
}

function fractionOf(el: HTMLElement): number {
  const max = el.scrollHeight - el.clientHeight;
  return max > 0 ? Math.min(1, Math.max(0, el.scrollTop / max)) : 0;
}

/** "wo 12 aug", as the app's bubble: enough to aim with, short enough for a bubble. */
function formatDay(day: string | null): string | null {
  if (!day) return null;
  const date = new Date(`${day}T12:00:00Z`);
  if (Number.isNaN(date.getTime())) return null;
  return date.toLocaleDateString(intlLocale(), {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
}

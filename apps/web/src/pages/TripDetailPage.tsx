import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal, flushSync } from 'react-dom';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { api, ApiError } from '../api/client';
import type { LiveFix, MediaItem, PhotoComment, RouteCollection, Trip } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { ChoiceOption, chooseModal, confirmModal } from '../components/confirm';
import { DayFilter, type TripDay } from '../components/DayFilter';
import { Icon } from '../components/Icon';
import { FastScroll } from '../components/FastScroll';
import { Lightbox } from '../components/Lightbox';
import { groupComments, type PhotoCommentsAdapter } from '../components/PhotoComments';
import { useReactions, type ReactionsView } from '../components/PhotoReactions';
import type { StoryAdapter } from '../components/PhotoStory';
import { MapLayersSheet } from '../components/MapLayersSheet';
import { TrainRouteSheet, type Station } from '../components/TrainRouteSheet';
import { MembersPanel } from '../components/MembersPanel';
import { PhotoBook } from '../components/PhotoBook';
import { SharePanel } from '../components/SharePanel';
import { SideResizer } from '../components/SideResizer';
import { SummaryPanel } from '../components/SummaryPanel';
import { Timeline } from '../components/Timeline';
import { TrackPointsEditor } from '../components/TrackPointsEditor';
import { TripMap, TripMapApi, Waypoint } from '../components/TripMap';
import { TripCover } from '../components/TripCover';
import { useCoverTone } from '../lib/coverTone';
import { latestOnly } from '../lib/latest';
import { coverVars, toneOf } from '../lib/vibe';
import { TripPlanner } from '../components/TripPlanner';
import type { TripNote } from '../components/DayNote';
import { homePoint } from '../lib/airports';
import { cityTrip } from '../lib/reach';
import { countStopPlaces, haversineKm, STOP_NEAR_KM, type PlannedStop } from '../lib/arc';
import { popWasOurs, useBackToClose } from '../lib/backStack';
import { useExit } from '../lib/useExit';
import { useSheetDismiss } from '../lib/useSheetDismiss';
import { listDeviceMedia } from '../lib/deviceMedia';
import { useNow } from '../lib/lastSeen';
import { canEditTrip } from '../lib/perm';
import { stableViewportHeight } from '../lib/native';
import { getMapStyle, getTripFacts } from '../lib/prefs';
import { countTravellers, FactId, resolveFacts } from '../lib/tripFacts';
import { onTrackerChange } from '../tracking/tracker';
import { TripAccessPage } from './TripAccessPage';
import { jumpToDay, stopLanding } from '../components/StopJump';
import { t } from '../i18n';
import { legTitle } from '../lib/legs';
import './tripdetail.css';
import { photoDay } from '../lib/photoDay';
import { endOfLastDay, localToday } from '../lib/tripDays';
import { inSentence } from '../lib/nameLimits';
import { NewestButton } from '../components/NewestButton';
import { SmartImage } from '../components/SmartImage';
import { newSince, rememberNewest, useSeenBefore } from '../lib/newestSeen';

// The page of the straight line (km tile): drawn by hand with the world's land and borders, so it stays out of the
// trip page's own bundle until somebody taps the kilometres.
const ReachPage = lazy(() => import('../components/ReachPage'));

/** The legs to and from home: not places the trip was at. */
const LEG_STOP_NAMES = new Set(['Heenreis', 'Terugreis', 'Heenvlucht', 'Terugvlucht']);

interface TripStats {
  distanceKm: number;
  countries: string[];
  days: number;
  photoCount: number;
}

export function TripDetailPage() {
  const { tripId } = useParams<{ tripId: string }>();
  const navigate = useNavigate();
  const { user } = useAuth();
  const [trip, setTrip] = useState<Trip | null>(null);
  const [routes, setRoutes] = useState<RouteCollection | null>(null);
  /** One day of the trip, or the whole thing (null). */
  const [day, setDay] = useState<string | null>(null);
  const [days, setDays] = useState<TripDay[]>([]);
  const [media, setMedia] = useState<MediaItem[]>([]);
  // The photo list could not be read: that is not a trip without photos, so the page says so.
  const [mediaFailed, setMediaFailed] = useState(false);
  const [visibleUsers, setVisibleUsers] = useState<Set<string>>(new Set());
  const [error, setError] = useState<string | null>(null);
  /** The trip refused to open: you are not on it (or it is gone). */
  const [noAccess, setNoAccess] = useState(false);
  const [addPointMode, setAddPointMode] = useState(false);
  const [lightboxIndex, setLightboxIndex] = useState<number | null>(null);
  /**
   * Opened from a group on the map: the viewer pages through only that
   * group, the photo in front first, as on the native apps. Null for the
   * whole timeline.
   */
  const [lightboxGroup, setLightboxGroup] = useState<MediaItem[] | null>(null);
  /** Read by the scroll handler, which is set up once per trip. */
  const lightboxOpenRef = useRef(false);
  lightboxOpenRef.current = lightboxIndex !== null;
  /** Opened from a photo's comment flag: straight onto the conversation. */
  const [lightboxComments, setLightboxComments] = useState(false);
  // Arriving from a trip card's avatars means "let me manage who is on this",
  // so the sheet is already open when the page paints. The flag is consumed
  // straight away, or closing it and reloading would just open it again.
  const [searchParams, setSearchParams] = useSearchParams();
  const [peopleOpen, setPeopleOpen] = useState(searchParams.get('people') === '1');
  const [peopleClosing, setPeopleClosing] = useState(false);
  useEffect(() => {
    if (!searchParams.has('people')) return;
    const next = new URLSearchParams(searchParams);
    next.delete('people');
    setSearchParams(next, { replace: true });
  }, [searchParams, setSearchParams]);
  const [currentLoc, setCurrentLoc] = useState<{ lat: number; lng: number } | null>(null);
  const [liveTracking, setLiveTracking] = useState(false);
  const [liveFixes, setLiveFixes] = useState<LiveFix[]>([]);
  // Ages next to each traveller tick on their own, between polls.
  const liveTick = useNow(5_000);
  // How many travellers are shown besides you. The pill keeps rendering the
  // last non-zero value so the counter doesn't read "+0" on its way out.
  // A guest is here to look at the trip, not to change it: no notes, no
  // waypoints, no drawing over the route, and a routeplanner that only reads.
  const canEdit = canEditTrip(trip, user?.id);
  /** The sheet follows your thumb back down, rather than only its own cross. */
  const peopleSheet = useSheetDismiss(() => closePeople());
  const [layersOpen, setLayersOpen] = useState(false);
  const [layersShown, layersClosing] = useExit(layersOpen, 240);
  // Where on the line the train sheet was opened from, so the rails it draws
  // land in the gap that was actually pressed. Held in a ref, not state:
  // the sheet has to keep its coordinates while it animates back out.
  const trainGapRef = useRef<{ lng: number; lat: number } | null>(null);
  const trainPrefillRef = useRef<{ from: string; to: string } | undefined>(undefined);
  const [trainOpen, setTrainOpen] = useState(false);
  const [trainShown, trainClosing] = useExit(trainOpen, 240);
  /**
   * Whose photos sit on the map, which is not the same question as whose route
   * does. Kept per trip in this browser: it is how you like to look at this
   * trip, not something about the trip itself.
   */
  const [photoUsers, setPhotoUsers] = useState<Set<string>>(new Set());
  // The word on the map when the photos are off comes and goes with a fade.
  const [photosOffShown, photosOffLeaving] = useExit(photoUsers.size === 0, 200);
  /** Where the pinned map currently ends, for anything that has to clear it. */
  const mapBottomRef = useRef(0);
  const mapTopOffset = useCallback(() => mapBottomRef.current, []);
  /**
   * Whether the fast-scroll grip may show itself.
   *
   * False while the map across the top is still folding away, in either
   * direction: the grip's track starts at the bottom of that map, so a grip
   * offered mid-fold rides the map instead of the list.
   */
  const fastArmedRef = useRef(true);
  const fastArmed = useCallback(() => fastArmedRef.current, []);
  const [pendingPoint, setPendingPoint] = useState<{ lng: number; lat: number } | null>(null);
  const [pointTime, setPointTime] = useState('');
  const [stops, setStops] = useState<PlannedStop[]>([]);
  const [stopsLoaded, setStopsLoaded] = useState(false);
  // A failed stops load is not an empty plan: the planner waits for a retry.
  const [stopsFailed, setStopsFailed] = useState(false);
  const [tab, setTab] = useState<'timeline' | 'plan'>('timeline');
  /**
   * Phone only: the map over the whole screen. Folded, it is a strip above the
   * photos, because the photos are what the page is for; a tap opens it out.
   */
  const [mapFull, setMapFullNow] = useState(false);
  /**
   * True while the map opens out or folds back. Set in the same render as
   * mapFull, so the browser never styles the new size without the transition
   * (from an effect, a layout read in between made the panel jump).
   */
  const [mapMoving, setMapMoving] = useState(false);
  const mapMoveTimer = useRef(0);
  const setMapFull = useCallback((open: boolean) => {
    window.clearTimeout(mapMoveTimer.current);
    setMapMoving(true);
    setMapFullNow(open);
    mapMoveTimer.current = window.setTimeout(() => setMapMoving(false), MAP_OPEN_MS + 40);
  }, []);
  useEffect(() => () => window.clearTimeout(mapMoveTimer.current), []);
  /** How far the folded map has been slid away by scrolling, in px. */
  const mapShiftRef = useRef(0);
  /** Re-applies the scroll position to the folded map (set by the effect below). */
  const refoldRef = useRef<() => void>(() => undefined);
  /** Points the camera at the photos in view again (set by the same effect). */
  const refocusRef = useRef<() => void>(() => undefined);
  const planPushedRef = useRef(false);
  const [planPick, setPlanPick] = useState<{ lat: number; lng: number } | null>(null);
  const [stats, setStats] = useState<TripStats | null>(null);
  const [reachOpen, setReachOpen] = useState(false);
  // Where the straight line starts from: the owner's own route, else the longest one, else the stops in order.
  const reachCoords = useMemo((): [number, number][] => {
    const features = routes?.features ?? [];
    const own = trip ? features.find((f) => f.properties.userId === trip.ownerId) : undefined;
    let best = own && own.geometry.coordinates.length > 0 ? own : undefined;
    if (!best) {
      for (const f of features) {
        if (!best || f.geometry.coordinates.length > best.geometry.coordinates.length) best = f;
      }
    }
    if (best && best.geometry.coordinates.length > 0) return best.geometry.coordinates;
    const dots: [number, number][] = [];
    for (const stop of stops) {
      if (stop.longitude !== null && stop.latitude !== null) dots.push([stop.longitude, stop.latitude]);
    }
    return dots;
  }, [routes, stops, trip]);
  // A city trip is worth how far it is from home (cityTrip), not the few kilometres walked there.
  const city = useMemo(() => {
    const home = homePoint();
    const found = home && stopsLoaded ? cityTrip(stops, home) : null;
    return found && home ? { ...found, home } : null;
  }, [stops, stopsLoaded]);
  const [notes, setNotes] = useState<TripNote[]>([]);
  const [comments, setComments] = useState<PhotoComment[]>([]);
  const [waypoints, setWaypoints] = useState<Waypoint[]>([]);
  // Tapping your own dot on the map opens today's raw fixes.
  const [pointsOpen, setPointsOpen] = useState(false);
  // Far enough down the timeline that getting back up is worth a button.
  const [scrolled, setScrolled] = useState(false);
  const [backTopShown, backTopClosing] = useExit(scrolled, 220);
  /** Until this moment, the timeline must not drag the camera around. */
  const suppressFocus = useRef(0);
  const scrollRef = useRef<HTMLElement>(null);
  const sideRef = useRef<HTMLElement>(null);
  const mapPanelRef = useRef<HTMLDivElement>(null);
  /** Set by the "back to the top" button, read when the page gets there. */
  const resetOnTop = useRef(false);
  const mapApiRef = useRef<TripMapApi | null>(null);
  const mediaRef = useRef<MediaItem[]>([]);
  mediaRef.current = media;

  // Map follows the timeline: as you scroll, focus the camera on the photos
  // currently visible in the list, so the map shows where you are in the trip.
  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    // Desktop scrolls the side column, mobile scrolls the page itself — listen
    // on both, or the map only follows the timeline on a phone.
    const scrollers = [el, sideRef.current].filter((n): n is HTMLElement => !!n);
    let focusTimer = 0;
    let lastKey = '';

    // The map shrink is driven purely by CSS (scroll-timeline) so it stays on
    // the compositor and never janks. Here we only move the camera to follow
    // the timeline, and only once scrolling settles.
    const focusVisible = () => {
      const api = mapApiRef.current;
      // While the page is smooth-scrolling back to the top, the photos flying
      // past would each pull the camera to themselves and the map would end up
      // wherever the scroll happened to finish.
      if (!api || suppressFocus.current > Date.now()) return;
      // Behind the photo viewer the grid scrolls along with the photo you are
      // on, and the map followed it: camera moves and fading markers on a map
      // nobody could see. It catches up once, when the viewer closes.
      if (lightboxOpenRef.current) return;
      // The top of the page belongs to the whole trip. Scrolling back up
      // resets the camera to it, and this used to immediately steal it back
      // for whichever photos happened to be under the fold — visible now that
      // the justified rows fit far more of the timeline on one screen.
      if (el.scrollTop < 40) return;
      // On a phone the map covers the top of the screen, as far down as it
      // has folded to; on desktop it's a separate column, so the whole
      // viewport height counts.
      const mapBottom = mapBottomRef.current;
      const coords: [number, number][] = [];
      const seen = new Set<string>();
      for (const node of document.querySelectorAll<HTMLElement>('[data-media-id]')) {
        const r = node.getBoundingClientRect();
        if (r.bottom < mapBottom || r.top > window.innerHeight) continue;
        const id = node.dataset.mediaId!;
        if (seen.has(id)) continue;
        seen.add(id);
        const m = mediaRef.current.find((x) => x.id === id);
        if (m && m.latitude !== null && m.longitude !== null) coords.push([m.longitude, m.latitude]);
      }
      if (coords.length === 0) return;
      const key = `${coords.length}:${coords[0]![0].toFixed(2)},${coords[0]![1].toFixed(2)}`;
      if (key === lastKey) return;
      lastKey = key;
      api.focusOn(coords);
    };

    /*
     * Mobile only: the pinned map gives up its bottom half as the page scrolls,
     * down to a floor so it always stays visible.
     *
     * Not by changing its height. That is a layout property, and writing it on
     * every frame of a scroll made the browser lay the page out again each
     * time — the shrink stuttered, and everything riding along with it (the
     * fast-scroll grip, the pills on the map) stuttered with it.
     *
     * The panel keeps its full height and is slid UP instead, which is a
     * transform and costs nothing; the map inside it is slid back DOWN by the
     * same amount, so its contents stay exactly where they were while the
     * panel's own overflow crops the bottom. The result on screen is identical
     * to the old shrink, and the only thing that changes per frame is a
     * transform the compositor can carry on its own.
     */
    const isMobile = window.matchMedia('(max-width: 900px)').matches;
    // Keyboard-independent height, so focusing an input never resizes the map.
    const vh = stableViewportHeight() / 100;
    // Kept low on purpose: the photos are the page, the map is the strip above
    // them. Tapping it opens it over the whole screen (mapFull).
    const startH = MAP_FOLDED * 100 * vh;
    const minH = MAP_FOLDED_MIN * 100 * vh;
    // The canvas is always a full screen tall and the panel only shows the top
    // of it, so opening the map out never has to resize the map itself.
    const fullH = 100 * vh;
    const maxShift = startH - minH;
    mapBottomRef.current = isMobile ? startH : 0;
    // Looked up once: a query per frame is the other half of the same problem.
    const panel = mapPanelRef.current;
    const inner = panel?.querySelector<HTMLElement>('.trip-map') ?? null;
    // The buttons in the map's corners are pinned to the viewport, but the
    // panel they live in is transformed as it shrinks — and a transformed
    // ancestor is what a fixed child is measured against, so they slid up the
    // screen with it. They ride back down with the map instead.
    const corners = panel
      ? Array.from(panel.querySelectorAll<HTMLElement>('.trip-fabs, .trip-fab-back'))
      : [];
    let shift = -1;
    let raf = 0;
    const shrinkMap = (force = false) => {
      if (!panel || !isMobile) return;
      // Opened out, the panel is the screen and the scroll does not move it.
      if (el.closest('.map-full') || el.classList.contains('map-full')) return;
      const next = Math.min(maxShift, Math.max(0, el.scrollTop));
      if (next === shift && !force) return;
      shift = next;
      mapShiftRef.current = next;
      panel.style.transform = `translate3d(0, ${-next}px, 0)`;
      // The corner buttons slide back down by the same amount, so they stay on
      // the visible bottom edge.
      const back = `translate3d(0, ${next}px, 0)`;
      for (const node of corners) node.style.transform = back;
      // The map itself only half of it: the crop then takes as much off the
      // top as off the bottom, and whatever sat in the middle of the strip
      // (the city of the day) stays in the middle while it narrows. Slid back
      // fully, the top stayed put and the middle disappeared under the edge.
      if (inner) inner.style.transform = `translate3d(0, ${next / 2}px, 0)`;
      mapBottomRef.current = startH - next;
      // Tell the map how much of its canvas is hidden, above and below, so it
      // frames photos in the visible strip rather than behind the timeline.
      // Applied on the next camera move, so this stays a cheap assignment
      // during the scroll.
      mapApiRef.current?.setHiddenBottom(fullH - startH + next / 2, next / 2);
    };
    shrinkMap();
    refoldRef.current = () => shrinkMap(true);
    refocusRef.current = () => {
      lastKey = '';
      focusVisible();
    };

    // The button back to the top belongs to a map that has finished shrinking:
    // offered before that, it sits over a map still folding itself away, and
    // it has to be gone again by the time scrolling back up starts unfolding
    // it. One line past the floor, in both directions.
    const backTopAt = isMobile ? maxShift + 80 : 260;
    // The grip is offered on the same line, for the same reason: on a desktop
    // there is no folding map above the list, so it is always welcome.
    const armAt = (top: number) => {
      fastArmedRef.current = !isMobile || top > backTopAt;
    };
    armAt(el.scrollTop);

    const onScroll = () => {
      // On rAF so the transform lands on the same frame the scroll is painted.
      if (!raf) raf = requestAnimationFrame(() => { raf = 0; shrinkMap(); });
      const top = el.scrollTop;
      setScrolled(top > backTopAt);
      armAt(top);
      // Back at the top: the camera has been walking along with the timeline,
      // so put it back on the trip as a whole. Also when the button did the
      // scrolling and the camera never wandered — see the button itself.
      if (top < 40 && (lastKey !== '' || resetOnTop.current)) {
        lastKey = '';
        resetOnTop.current = false;
        // The map is back at its full height here, but the height update is
        // deferred to a frame — so without this the camera was still being
        // told that a quarter of the canvas was hidden behind the sheet, and
        // framed the trip for a strip that no longer existed. That is why
        // scrolling back to the top landed somewhere other than where opening
        // the trip does, with the first days tucked under the buttons.
        shrinkMap();
        // The map is whole again here, so none of it is hidden. Reading the
        // scroll for that gives the last few pixels of the smooth scroll as a
        // hidden strip, and the camera pulls back to clear a sheet that is no
        // longer there.
        mapApiRef.current?.setHiddenBottom(isMobile ? fullH - startH : 0);
        mapApiRef.current?.resetView();
      }
      window.clearTimeout(focusTimer);
      // Only once the scroll rests: a camera that set off at every short pause
      // had to move every photo on the map while the next scroll was already
      // painting, which is what made a trip with many photos stutter.
      focusTimer = window.setTimeout(focusVisible, 420);
    };
    for (const node of scrollers) node.addEventListener('scroll', onScroll, { passive: true });
    return () => {
      for (const node of scrollers) node.removeEventListener('scroll', onScroll);
      if (raf) cancelAnimationFrame(raf);
      window.clearTimeout(focusTimer);
    };
  }, [trip]);

  // Opening the map out and folding it back. The panel grows over the screen
  // (CSS, on the compositor) while the camera frames the whole trip again for
  // the size it is getting; the canvas underneath was full height all along.
  const mapFullSeen = useRef(false);
  useEffect(() => {
    // Not on the first render: the map frames itself when it loads.
    if (!mapFullSeen.current) {
      mapFullSeen.current = true;
      return;
    }
    const panel = mapPanelRef.current;
    const map = mapApiRef.current;
    if (!panel) return;
    if (mapFull) {
      for (const node of panel.querySelectorAll<HTMLElement>('.trip-map, .trip-fabs, .trip-fab-back')) {
        node.style.transform = 'none';
      }
      panel.style.transform = 'none';
      map?.setHiddenBottom(0);
      // The whole trip is framed again for the whole screen. A day or the
      // photos further down stay where they were, with more map around them.
      if (mapShiftRef.current === 0 && day === null) map?.resetView();
    } else {
      refoldRef.current();
      // Folded, the camera goes back to what the page is showing: the photos
      // in view further down, the day when one is picked, else the trip.
      if (mapShiftRef.current > 0) refocusRef.current();
      else if (day !== null) map?.focusOn(dayCoords(routes, mediaRef.current, day));
      else map?.resetView();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mapFull]);

  // The viewer closed: the map catches up with the photos now in view.
  const lightboxWasOpen = useRef(false);
  useEffect(() => {
    const open = lightboxIndex !== null;
    if (lightboxWasOpen.current && !open) refocusRef.current();
    lightboxWasOpen.current = open;
  }, [lightboxIndex]);

  // The planner needs the map where it is, under its form.
  useEffect(() => {
    if (tab !== 'timeline') setMapFullNow(false);
  }, [tab]);


    // Live "you are here" dot, sourced ONLY from the tracker. The browser's
  // geolocation was previously used as a fallback, which made the website ask
  // for location permission on every trip page — it now never does.
  useEffect(() => {
    return onTrackerChange((s) => {
      // Any recent fix places the "you are here" dot, including the single one
      // taken at app start — you shouldn't have to be tracking THIS trip to see
      // where you are on its map.
      if (s.lastFix && Date.now() - s.lastFix.at < 30 * 60_000) {
        setCurrentLoc({ lat: s.lastFix.lat, lng: s.lastFix.lng });
      }
      setLiveTracking(s.tripId === tripId && !!tripId);
    });
  }, [tripId]);

  // Live "who's where": poll each traveller's latest fix (Snap-map style).
  useEffect(() => {
    if (!tripId) return;
    let alive = true;
    const load = () =>
      api<LiveFix[]>(`/trips/${tripId}/live`)
        .then((f) => alive && setLiveFixes(f))
        .catch(() => undefined);
    load();
    const t = window.setInterval(load, 30_000);
    return () => {
      alive = false;
      window.clearInterval(t);
    };
  }, [tripId]);

  // Every reload of the line goes through here, so switching to a day is not
  // something the next "the route changed" refetch can quietly undo.
  const dayRef = useRef<string | null>(null);
  dayRef.current = day;
  // Route answers can land out of order (tap day 3, then 4; or a live reload in
  // between), so only the newest request may set the line.
  const nextRouteRequest = useRef(latestOnly()).current;
  const reloadRoutes = useCallback(() => {
    if (!tripId) return;
    const isLatest = nextRouteRequest();
    const filter = dayRef.current ? `?day=${dayRef.current}` : '';
    api<RouteCollection>(`/trips/${tripId}/route${filter}`)
      .then((collection) => {
        if (isLatest()) setRoutes(collection);
      })
      .catch(() => undefined);
  }, [tripId, nextRouteRequest]);

  const loadData = useCallback(() => {
    if (!tripId) return;
    api<Trip>(`/trips/${tripId}`)
      .then((t) => {
        setTrip(t);
        // Default to the owner's + your own track, so multiple travellers'
        // routes don't cross by default — toggle the rest on via the chips.
        // As a guest you are not on this trip: putting your own id in here
        // counted you as a traveller whose route was being shown.
        const mine = canEditTrip(t, user?.id) ? user?.id : undefined;
        setVisibleUsers((cur) =>
          cur.size > 0 ? cur : new Set([t.ownerId, mine].filter((x): x is string => !!x)),
        );
        // Photos on the map: everybody's, unless this browser was told
        // otherwise for this trip. An empty array is a real answer ("none"),
        // so only a missing key falls back to all of them.
        setPhotoUsers((cur) => {
          if (cur.size > 0) return cur;
          try {
            const raw = localStorage.getItem(`mms.map.photos.${t.id}`);
            if (raw) return new Set(JSON.parse(raw) as string[]);
          } catch {
            /* fall through to everybody */
          }
          return new Set(t.members.map((m) => m.userId));
        });
      })
      .catch((err: Error) => {
        // The server answers 404 for a trip you are not on, whether or not it
        // exists — so this is the door, not a dead end. The access screen asks
        // the server what it may say and offers to knock.
        if (err instanceof ApiError && err.status === 404) setNoAccess(true);
        else setError(err.message);
      });
    reloadRoutes();
    // The server's photos, plus any that were left on this phone. They are the
    // same thing to everything downstream — timeline, map, lightbox — so they
    // arrive as one list, sorted by when they were taken like the server's own.
    Promise.all([
      api<MediaItem[]>(`/trips/${tripId}/media`).catch(() => null),
      listDeviceMedia(tripId).catch(() => [] as MediaItem[]),
    ])
      .then(([remote, local]) => {
        setMediaFailed(remote === null);
        // Not read: what the page already showed stays, else at least the photos on this phone.
        if (remote === null) setMedia((shown) => (shown.length > 0 ? shown : local));
        else
          setMedia(
            local.length === 0
              ? remote
              : [...remote, ...local].sort((a, b) => a.takenAt.localeCompare(b.takenAt)),
          );
      })
      .catch(() => undefined);
    api<PlannedStop[]>(`/trips/${tripId}/stops`)
      .then((list) => {
        setStops(list);
        setStopsFailed(false);
      })
      .catch(() => setStopsFailed(true))
      // Counted only once they are in: on an empty list the stops tile would be
      // missing first and pop in a moment later.
      .finally(() => setStopsLoaded(true));
    api<TripStats>(`/trips/${tripId}/stats`).then(setStats).catch(() => undefined);
    api<TripNote[]>(`/trips/${tripId}/notes`).then(setNotes).catch(() => undefined);
    api<PhotoComment[]>(`/trips/${tripId}/comments`).then(setComments).catch(() => undefined);
    api<Waypoint[]>(`/trips/${tripId}/points`).then(setWaypoints).catch(() => undefined);
    api<TripDay[]>(`/trips/${tripId}/days`).then(setDays).catch(() => undefined);
  }, [tripId, reloadRoutes]);

  // Picking a day fetches that day's line and runs the light along it, the way
  // the home globe lights up the trip you point at. Going back to the whole
  // trip just reloads: nothing to single out.
  const firstDayRender = useRef(true);
  useEffect(() => {
    if (firstDayRender.current) {
      firstDayRender.current = false;
      return;
    }
    if (!tripId) return;
    const filter = day ? `?day=${day}` : '';
    const isLatest = nextRouteRequest();
    api<RouteCollection>(`/trips/${tripId}/route${filter}`)
      .then((collection) => {
        if (!isLatest()) return;
        setRoutes(collection);
        if (!day) {
          // Back to the whole trip: frame the whole trip again.
          mapApiRef.current?.resetView();
          return;
        }
        // A day is a much smaller thing than a trip, and looking at it on the
        // trip's own camera means a dot somewhere in a continent. Frame the
        // day first, then run the light along it once the camera has settled.
        const coords = dayCoords(collection, mediaRef.current, day);
        if (coords.length > 0) mapApiRef.current?.focusOn(coords);
        window.setTimeout(() => mapApiRef.current?.glowRoutes(), coords.length > 0 ? 780 : 150);
      })
      .catch(() => undefined);
  }, [day, tripId, nextRouteRequest]);

  const deleteWaypoint = useCallback(
    async (id: string) => {
      if (!tripId) return;
      await api(`/trips/${tripId}/points/${id}`, { method: 'DELETE' });
      setWaypoints((cur) => cur.filter((w) => w.id !== id));
      reloadRoutes();
    },
    [tripId, reloadRoutes],
  );

  const saveNote = useCallback(
    async (day: string, body: string) => {
      if (!tripId) return;
      setNotes(await api<TripNote[]>(`/trips/${tripId}/notes`, { method: 'PUT', body: { day, body } }));
    },
    [tripId],
  );

  const deleteNote = useCallback(
    async (noteId: string) => {
      if (!tripId) return;
      await api(`/trips/${tripId}/notes/${noteId}`, { method: 'DELETE' });
      setNotes((cur) => cur.filter((n) => n.id !== noteId));
    },
    [tripId],
  );

  const grouped = useMemo(() => groupComments(comments), [comments]);

  const putReaction = useCallback(
    async (target: string, kind: string | null) => {
      if (!tripId) return;
      const path = target.startsWith('c:') ? `comments/${target.slice(2)}` : `media/${target}`;
      await api(`/trips/${tripId}/${path}/reaction`, { method: 'PUT', body: { kind } });
    },
    [tripId],
  );
  const reactions = useReactions(
    () =>
      tripId ? api<ReactionsView>(`/trips/${tripId}/reactions`) : Promise.reject(new Error('no trip')),
    putReaction,
  );

  // In the app you answer under your own name, and may tidy up after visitors.
  const commentsAdapter = useMemo<PhotoCommentsAdapter>(
    () => ({
      list: grouped.list,
      askName: false,
      reactions,
      post: async (target, body) => {
        if (!tripId) return;
        const path = 'mediaId' in target ? `media/${target.mediaId}` : `days/${target.day}`;
        const added = await api<PhotoComment>(`/trips/${tripId}/${path}/comments`, {
          method: 'POST',
          body: { body },
        });
        setComments((list) => [...list, added]);
      },
      remove: async (comment) => {
        if (!tripId) return;
        await api(`/trips/${tripId}/comments/${comment.id}`, { method: 'DELETE' });
        setComments((list) => list.filter((c) => c.id !== comment.id));
      },
    }),
    [grouped, tripId, reactions],
  );

  // The story with a photo: saved on the server, then put on the photo in place, so the flag in the timeline and a
  // reopened viewer are right without a reload. Only those who may write the days' stories get the pencil.
  const stories = useMemo<StoryAdapter | undefined>(
    () =>
      canEdit && tripId
        ? {
            save: async (item, text) => {
              const saved = await api<{ id: string; caption: string | null }>(
                `/trips/${tripId}/media/${item.id}/caption`,
                { method: 'PUT', body: { body: text } },
              );
              setMedia((list) => list.map((m) => (m.id === saved.id ? { ...m, caption: saved.caption } : m)));
            },
          }
        : undefined,
    [canEdit, tripId],
  );

  useEffect(loadData, [loadData]);

  // On the routeplanner tab, trap the back gesture so it returns to the timeline
  // instead of leaving the trip page altogether.
  useEffect(() => {
    if (tab === 'plan') {
      window.history.pushState({ mmsPlan: true }, '');
      planPushedRef.current = true;
      const onPop = (e: PopStateEvent) => {
        // If popping returned to the mmsPlan state (e.g. after closing FlightSheet or PlaceSheet),
        // remain on the plan tab instead of switching to timeline.
        if (e.state?.mmsPlan) {
          return;
        }
        planPushedRef.current = false;
        setTab('timeline');
      };
      window.addEventListener('popstate', onPop);
      return () => window.removeEventListener('popstate', onPop);
    }
    // Left the planner via the tab button — consume the trapped history entry so
    // one back press doesn't just eat the phantom state.
    if (planPushedRef.current) {
      planPushedRef.current = false;
      window.history.back();
    }
  }, [tab]);

  const handleMapClick = useCallback(
    (lngLat: { lng: number; lat: number }) => {
      // On the planner tab a tap picks the location for the next stop.
      if (tab === 'plan') {
        setPlanPick({ lat: lngLat.lat, lng: lngLat.lng });
        return;
      }
      if (!addPointMode) return;
      setPendingPoint(lngLat);
      setPointTime((current) => current || defaultPointTime(trip));
    },
    [addPointMode, trip, tab],
  );

  /**
   * Long-press on the map: what to do with the line you pressed.
   *
   * Three answers, and which of them are on offer depends on what is actually
   * there: an automatically drawn stretch can be taken back, a planned leg can
   * be hidden (or shown again), and anything with a straight gap can be routed
   * over real roads. A yes/no box could only ever ask one of them.
   */
  const handleLongPress = useCallback(
    async (lngLat: { lng: number; lat: number }, at: { x: number; y: number }) => {
      if (!tripId || tab === 'plan' || !canEdit) return;
      // Asked for, not waited for. Whether an auto-drawn stretch sits here is
      // the one thing only the server knows, and holding the menu shut until
      // it answered made a long press feel like it had not registered.
      const onDrawn = api<{ near: boolean }>(
        `/trips/${tripId}/route-fill/near?lng=${lngLat.lng}&lat=${lngLat.lat}`,
      ).catch(() => ({ near: false }));
      const leg = nearestLeg(stops, lngLat);
      // What the plan says this leg was decides which way of drawing it is the
      // obvious one. On a train leg the road router is the wrong tool, and
      // offering it first sent people down the motorway alongside the rails.
      const byTrain = leg?.travelMode === 'TRAIN';

      const choices: ChoiceOption[] = [];
      const draw: ChoiceOption = {
        id: 'draw',
        label: t('trip.line.draw'),
        hint: t('trip.line.drawHint'),
        primary: !byTrain,
      };
      const train: ChoiceOption = {
        id: 'train',
        label: t('trip.train.title'),
        hint: byTrain
          ? t('trip.line.trainHintLeg', { name: legTitle(leg!.name) })
          : t('trip.line.trainHint'),
        primary: byTrain,
      };
      choices.push(...(byTrain ? [train, draw] : [draw, train]));
      // Only offered where there is something to wipe, so it comes in with the
      // server's answer rather than holding the whole menu up for it.
      const more = onDrawn.then(({ near }) =>
        near
          ? [
              {
                id: 'undraw',
                label: t('trip.line.undraw'),
                hint: t('trip.line.undrawHint'),
                danger: true,
              },
            ]
          : [],
      );
      if (leg) {
        choices.push(
          leg.hideLeg
            ? {
                id: 'show',
                label: t('trip.line.show', { name: legTitle(leg.name) }),
                hint: t('trip.line.showHint'),
              }
            : {
                id: 'hide',
                label: t('trip.line.hide', { name: legTitle(leg.name) }),
                hint: t('trip.line.hideHint'),
                danger: true,
              },
        );
      }
      if (choices.length === 0) return;

      const picked = await chooseModal({
        title: t('trip.line.title'),
        body: t('trip.line.body'),
        choices,
        more,
        at,
      });
      if (!picked) return;

      // The train needs two stations before anything can be drawn, so it opens
      // the sheet that asks for them instead of doing the work here.
      if (picked === 'train') {
        trainGapRef.current = lngLat;
        // The two places the leg runs between, so the station boxes can look
        // them up themselves instead of being handed an empty form.
        const route = stops.filter((s) => !s.parentStopId);
        const at = leg ? route.findIndex((s) => s.id === leg.id) : -1;
        const before = at > 0 ? route[at - 1] : null;
        trainPrefillRef.current =
          leg && before ? { from: before.name, to: leg.name } : undefined;
        setTrainOpen(true);
        return;
      }

      try {
        if (picked === 'draw') {
          await api(`/trips/${tripId}/route-fill`, {
            method: 'POST',
            body: { lat: lngLat.lat, lng: lngLat.lng },
          });
        } else if (picked === 'undraw') {
          await api(`/trips/${tripId}/route-fill?lng=${lngLat.lng}&lat=${lngLat.lat}`, {
            method: 'DELETE',
          });
        } else if (leg) {
          const next = picked === 'hide';
          setStops((cur) => cur.map((s) => (s.id === leg.id ? { ...s, hideLeg: next } : s)));
          await api(`/trips/${tripId}/stops/${leg.id}`, {
            method: 'PATCH',
            body: { hideLeg: next },
          });
        }
        reloadRoutes();
      } catch (err) {
        setError(err instanceof Error ? err.message : t('trip.train.error.generic'));
      }
    },
    [tripId, tab, canEdit, stops],
  );

  async function savePoint() {
    if (!tripId || !pendingPoint) return;
    try {
      await api(`/trips/${tripId}/points`, {
        method: 'POST',
        body: {
          latitude: pendingPoint.lat,
          longitude: pendingPoint.lng,
          recordedAt: new Date(pointTime).toISOString(),
        },
      });
      setPendingPoint(null);
      reloadRoutes();
      api<Waypoint[]>(`/trips/${tripId}/points`).then(setWaypoints).catch(() => undefined);
    } catch (err) {
      setError(err instanceof Error ? err.message : t('trip.point.saveFailed'));
    }
  }

  async function leaveTrip() {
    if (!trip || !user) return;
    const ok = await confirmModal({
      title: t('trips.leave.title'),
      body: t('trips.leave.body', { title: inSentence(trip.title) }),
      confirmLabel: t('trips.leave.confirm'),
      danger: true,
    });
    if (!ok) return;
    await api(`/trips/${trip.id}/members/${user.id}`, { method: 'DELETE' });
    navigate('/');
  }

  // Animate the sheet out before unmounting so the blur/backdrop don't snap.
  const closePeople = useCallback(() => {
    setPeopleClosing(true);
    window.setTimeout(() => {
      setPeopleOpen(false);
      setPeopleClosing(false);
    }, 240);
  }, []);

  // Same trap for the "Mensen & delen" sheet: a back gesture should close
  // the sheet, not walk out of the trip.
  useEffect(() => {
    if (!peopleOpen || peopleClosing) return;
    window.history.pushState({ mmsPeople: true }, '');
    let popped = false;
    const onPop = () => {
      // A sheet above this one consuming its own entry, not a back gesture.
      if (popWasOurs()) return;
      popped = true;
      closePeople();
    };
    window.addEventListener('popstate', onPop);
    return () => {
      window.removeEventListener('popstate', onPop);
      // Closed with the ✕ instead — consume the entry we pushed.
      if (!popped) window.history.back();
    };
  }, [peopleOpen, peopleClosing, closePeople]);

  /** Where the trip was on a day: the last real stop it was at, for the day list. */
  const placeOfDay = useCallback(
    (d: string) => {
      const at = stops.filter(
        (s) =>
          !s.parentStopId &&
          !LEG_STOP_NAMES.has(s.name) &&
          s.arrivalDate.slice(0, 10) <= d &&
          (d < s.departureDate.slice(0, 10) || s.arrivalDate.slice(0, 10) === d),
      );
      return at.length > 0 ? at[at.length - 1]!.name : null;
    },
    [stops],
  );

  /**
   * The choice before "all on" or "all off", so a second tap on the lit one
   * puts it back, as on the native apps.
   */
  const photosBeforeAll = useRef<string[] | null>(null);

  const setAllPhotoUsers = useCallback(
    (ids: string[]) => {
      setPhotoUsers(new Set(ids));
      try {
        localStorage.setItem(`mms.map.photos.${tripId}`, JSON.stringify(ids));
      } catch {
        /* see above */
      }
    },
    [tripId],
  );

  const togglePhotoUser = useCallback(
    (userId: string) => {
      setPhotoUsers((current) => {
        const next = new Set(current);
        if (next.has(userId)) next.delete(userId);
        else next.add(userId);
        try {
          localStorage.setItem(`mms.map.photos.${tripId}`, JSON.stringify([...next]));
        } catch {
          /* storage off: the choice simply lasts as long as the page does */
        }
        return next;
      });
    },
    [tripId],
  );

  const toggleUser = useCallback((userId: string) => {
    setVisibleUsers((current) => {
      const next = new Set(current);
      if (next.has(userId)) next.delete(userId);
      else next.add(userId);
      return next;
    });
  }, []);

  /**
   * Only travellers who actually put something on this map.
   *
   * A companion who never tracked and never added a photo has nothing to show
   * or hide, so offering them as a filter is a switch that does nothing.
   */
  const shownMembers = useMemo(() => {
    if (!trip) return [];
    const contributed = new Set<string>();
    for (const feature of routes?.features ?? []) {
      if (feature.geometry.coordinates.length > 0) contributed.add(feature.properties.userId);
    }
    for (const item of media) contributed.add(item.userId);
    for (const fix of liveFixes) contributed.add(fix.userId);
    return trip.members.filter((m) => contributed.has(m.userId));
  }, [trip, routes, media, liveFixes]);

  /**
   * Whose name the filter pill carries.
   *
   * Yours, when you are one of the travellers. On somebody else's trip you are
   * not: the pill said "Mark" beside a map with none of Mark on it, and offered
   * to switch him on. It now names the person whose route you came to look at.
   */
  const primaryMember =
    shownMembers.find((m) => m.userId === user?.id) ?? shownMembers[0] ?? null;

  // The day filter reaches the photos as well as the line: a day's map with
  // the whole trip's photos on it is not that day.
  // The stops that day covers. A stop's stay runs from its arrival to its
  // departure, so "which places was I in on this day" is a range test.
  const visibleStops = useMemo(
    () =>
      day === null
        ? stops
        : stops.filter((stop) => stop.arrivalDate <= day && day <= stop.departureDate),
    [stops, day],
  );

  const visibleMedia = useMemo(
    () =>
      media.filter(
        (m) => visibleUsers.has(m.userId) && (day === null || photoDay(m) === day),
      ),
    [media, visibleUsers, day],
  );

  // The map's own set, and its own question: whose photos are ON THE MAP is
  // not whose route is, and not what the timeline below it lists. It can be
  // narrowed to one traveller, or emptied altogether, leaving nothing but the
  // line.
  const mapMedia = useMemo(
    () =>
      media.filter(
        (m) => photoUsers.has(m.userId) && (day === null || photoDay(m) === day),
      ),
    [media, photoUsers, day],
  );

  // Your own "you are here" dot only belongs on a trip that is CURRENTLY running
  // (between start and end) — not on every past/future trip's map.
  const tripActive =
    !!trip &&
    trip.startDate.slice(0, 10) <= localToday() &&
    endOfLastDay(trip.endDate) >= Date.now();

  // While the trip is on and there are photos since your last visit: straight to the newest ones (Mark). With every photo
  // on one day that day already stands at the top, and a button to it would go nowhere. The timeline itself keeps
  // running from the first day to the last.
  const seenKey = `mms.newest.seen.${tripId}`;
  const seenBefore = useSeenBefore(seenKey);
  const newest = useMemo(() => {
    if (!tripActive || visibleMedia.length === 0) return [];
    if (seenBefore !== null && !newSince(visibleMedia, seenBefore)) return [];
    const first = photoDay(visibleMedia[0]!);
    return visibleMedia.some((m) => photoDay(m) !== first) ? visibleMedia.slice(-3) : [];
  }, [tripActive, visibleMedia, seenBefore]);
  useEffect(() => {
    const last = media[media.length - 1];
    if (last) rememberNewest(seenKey, last.takenAt);
  }, [media, seenKey]);

  // The button that puts the map back on you is offered exactly when your own
  // dot is on the map to go back to.
  const showLocate = canEdit && (liveTracking || tripActive);

  /**
   * Which stop a photo was taken at, for the "make this the stop's face" action
   * and for the place name over a photo the trip placed itself.
   *
   * The day it was taken used to be the whole answer, and on a travel day that
   * is the wrong one: you photograph Madrid in the morning, arrive in Granada
   * after lunch, and the viewer offers to make the picture of Madrid the face
   * of Granada. So where it was taken comes first. Of the stops whose stay
   * covers that day, the nearest one to the photo, as long as the photo really
   * was there; failing that, any stop of the trip it was taken at, whatever
   * the itinerary says about which day that was; and only when the photo has
   * no position at all does the calendar decide on its own.
   *
   * A day trip counts here when the photo was taken at it. It is a place you
   * were, and it wears a face of its own above the timeline.
   */
  const stopForPhoto = useCallback(
    (item: { takenAt: string; takenAtLocal?: string | null; latitude?: number | null; longitude?: number | null }) => {
      // The way there and back is never the place a photo was taken (a photo near home landed on "Heenreis").
      const places = stops.filter(
        (s) => !['Heenreis', 'Terugreis', 'Heenvlucht', 'Terugvlucht'].includes(s.name),
      );
      const day = photoDay(item);
      const covers = (s: PlannedStop) =>
        s.arrivalDate.slice(0, 10) <= day && day <= s.departureDate.slice(0, 10);

      if (item.latitude != null && item.longitude != null) {
        const here: [number, number] = [item.longitude, item.latitude];
        const byDistance = (list: PlannedStop[]) =>
          list
            .filter((s) => s.latitude != null && s.longitude != null)
            .map((s) => ({ stop: s, km: haversineKm([s.longitude!, s.latitude!], here) }))
            .sort((a, b) => a.km - b.km)[0];
        // Taken at a place (8 km): the nearest one, of two as near (a stop visited twice) the one of its
        // own day. Without this a photo taken in Monachil offered "Cover van Granada", 8 km away.
        const at = places
          .filter((s) => s.latitude != null && s.longitude != null)
          .map((s) => ({ stop: s, km: haversineKm([s.longitude!, s.latitude!], here) }))
          .filter((x) => x.km <= 8)
          .sort((a, b) => a.km - b.km);
        if (at.length > 0) {
          const pick = at.find((x) => x.km <= at[0]!.km + 1 && covers(x.stop)) ?? at[0]!;
          return { id: pick.stop.id, name: pick.stop.name };
        }
        const onTheDay = byDistance(places.filter(covers));
        const best =
          onTheDay && onTheDay.km <= STOP_NEAR_KM ? onTheDay : byDistance(places);
        if (best && best.km <= STOP_NEAR_KM) return { id: best.stop.id, name: best.stop.name };
      }

      const stop = places.find((s) => !s.parentStopId && covers(s));
      return stop ? { id: stop.id, name: stop.name } : null;
    },
    [stops],
  );

  const setStopCover = useCallback(
    async (stopId: string, mediaId: string) => {
      if (!tripId) return;
      const updated = await api<PlannedStop[]>(`/trips/${tripId}/stops/${stopId}`, {
        method: 'PATCH',
        body: { coverMediaId: mediaId },
      });
      setStops(updated);
    },
    [tripId],
  );

  // Keep the timeline in sync with the open photo: switch to the Tijdlijn tab
  // and scroll the matching thumbnail into view.
  const openPhoto = useCallback(
    (mediaId: string) => {
      const idx = visibleMedia.findIndex((m) => m.id === mediaId);
      if (idx >= 0) {
        setLightboxGroup(null);
        setLightboxIndex(idx);
        return;
      }
      // A photo on the map belonging to somebody whose route you are not
      // following: the timeline has never heard of it. Asking for it the way a
      // search result does switches that traveller on and opens it.
      if (media.some((m) => m.id === mediaId)) {
        const next = new URLSearchParams(searchParams);
        next.set('photo', mediaId);
        setSearchParams(next, { replace: true });
      }
    },
    [visibleMedia, media, searchParams, setSearchParams],
  );

  const scrollTimelineTo = useCallback((mediaId: string) => {
    requestAnimationFrame(() => {
      const el = document.querySelector(`[data-media-id="${mediaId}"]`);
      el?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    });
  }, []);

  // Arriving from a search result means "show me this photo", so the lightbox
  // opens on it as soon as the trip's media are in. The parameter is consumed
  // straight away, or closing the photo and reloading would reopen it.
  useEffect(() => {
    const wanted = searchParams.get('photo');
    if (!wanted) return;
    if (media.length === 0) return; // photos still on their way

    const item = media.find((m) => m.id === wanted);
    // Arriving from a search at somebody else's photo: their pictures are not
    // on screen yet, so the lightbox would have nothing to open. Switch that
    // traveller on and let the next pass find it.
    if (item && !visibleUsers.has(item.userId)) {
      setVisibleUsers((current) => new Set(current).add(item.userId));
      return;
    }
    // Same for a day filter left on: the photo may belong to another day.
    const index = visibleMedia.findIndex((m) => m.id === wanted);
    if (index < 0 && item && day !== null) {
      setDay(null);
      return;
    }
    if (index >= 0) setLightboxIndex(index);
    const next = new URLSearchParams(searchParams);
    next.delete('photo');
    setSearchParams(next, { replace: true });
  }, [searchParams, setSearchParams, visibleMedia, visibleUsers, media, day]);

  // Arriving from somebody's list of places or flights means "show me the
  // photos from there": the timeline scrolls to that stop the way its own
  // tile on the rail would, once the stops and photos are in and laid out.
  useEffect(() => {
    const wanted = searchParams.get('stop');
    if (!wanted || stops.length === 0 || media.length === 0) return;
    if (tab !== 'timeline') {
      setTab('timeline');
      return;
    }
    if (day !== null) {
      setDay(null);
      return;
    }
    // After the page has settled: the map folds and the photos take their
    // height in the first frames, and a jump measured before that lands short.
    // Consumed only then, or the param going away cancelled its own jump.
    const timer = window.setTimeout(() => {
      const next = new URLSearchParams(searchParams);
      next.delete('stop');
      setSearchParams(next, { replace: true });
      const stop = stops.find((s) => s.id === wanted);
      if (!stop) return;
      const shown = [...document.querySelectorAll<HTMLElement>('.timeline-day[data-day]')].map(
        (el) => el.dataset.day!,
      );
      const landing = stopLanding(stop, shown, visibleMedia);
      if (landing) jumpToDay(landing.day, landing.anchorId);
    }, 450);
    return () => window.clearTimeout(timer);
  }, [searchParams, setSearchParams, stops, media, visibleMedia, tab, day]);

  const lightboxItems = lightboxGroup ?? visibleMedia;
  useEffect(() => {
    if (lightboxIndex === null) return;
    const item = lightboxItems[lightboxIndex];
    if (!item) return;
    scrollTimelineTo(item.id);
  }, [lightboxIndex, lightboxItems, scrollTimelineTo]);

  // The page wears its cover (Mark): its figures, pencil and chips take a tint of the cover's colour.
  const coverTone = useCoverTone(trip?.resolvedCoverId);
  const toned = coverVars(coverTone, trip?.color);

  if (noAccess && tripId) return <TripAccessPage tripId={tripId} />;

  // Nothing until the trip itself has answered. Painting the map first meant a
  // trip you have no access to flashed its (empty) map for a moment before the
  // door closed in front of it.
  if (!trip && !error) return <main className="page trip-detail-wait" />;

  if (error) {
    return (
      <main className="page">
        <p className="error-text">{error}</p>
        <Link to="/" className="btn btn-ghost">
          <Icon name="arrow-left" size={16} /> {t('trip.backToTrips')}
        </Link>
      </main>
    );
  }

  return (
    <main
      className={`trip-detail fade-in ${mapFull ? 'map-full' : ''} ${
        mapMoving ? 'map-animating' : ''
      } ${tab === 'timeline' ? 'map-foldable' : ''} ${toned ? 'cover-toned' : ''}`}
      style={toned}
      ref={scrollRef}
    >
      <div className="trip-map-panel card" ref={mapPanelRef}>
        {/* Opened out, the corner button folds the map back up rather than
            leaving the trip; the back gesture does the same. */}
        {mapFull ? (
          <button
            type="button"
            className="trip-fab trip-fab-back"
            aria-label={t('trip.map.shrink')}
            onClick={() => setMapFull(false)}
          >
            <Icon name="chevron-up" size={20} />
          </button>
        ) : (
          <Link to="/" className="trip-fab trip-fab-back" aria-label={t('trip.map.allTrips')}>
            <Icon name="arrow-left" size={20} />
          </Link>
        )}
        {mapFull && <MapFullBack onBack={() => setMapFull(false)} />}
        {trip && (
          <div className="trip-fabs">
            <button
              className="trip-fab"
              aria-label={t('trip.people')}
              onClick={() => setPeopleOpen(true)}
            >
              <Icon name="share" size={20} />
            </button>
            {/* What the map is showing, and whose. Used once and then left
                alone, which is why it is a button and not a pill parked over
                the map. */}
            <button
              className="trip-fab"
              aria-label={t('trip.layers.title')}
              onClick={() => setLayersOpen(true)}
            >
              <Icon name="map" size={20} />
            </button>
            {trip.ownerId === user?.id && (
              <Link
                to={`/trips/${tripId}/settings`}
                className="trip-fab"
                aria-label={t('tripSettings.title')}
              >
                <Icon name="gear" size={20} />
              </Link>
            )}
          </div>
        )}
        <TripMap
          routes={routes}
          media={mapMedia}
          hidePhotos={photoUsers.size === 0}
          // One day means that day's places too: the planner's line from stop
          // to stop was still drawing legs across countries nobody travelled
          // that day.
          stops={visibleStops}
          autoFit={day === null}
          // Hand-placed points are editing scaffolding: they belong in the
          // points editor, where you can drag them, not scattered over the
          // trip's own map.
          waypoints={addPointMode && canEdit ? waypoints : undefined}
          onWaypointDelete={addPointMode && canEdit ? deleteWaypoint : undefined}
          visibleUsers={visibleUsers}
          onMapClick={handleMapClick}
          onLongPress={handleLongPress}
          onSelfClick={canEdit ? () => setPointsOpen(true) : undefined}
          onPhotoOpen={openPhoto}
          onPhotoFocus={scrollTimelineTo}
          onPhotoGroup={(ids, frontId) => {
            const byId = new Map(media.map((m) => [m.id, m]));
            const group = [frontId, ...ids.filter((id) => id !== frontId)]
              .map((id) => byId.get(id))
              .filter((m): m is MediaItem => Boolean(m));
            if (group.length === 0) return;
            setLightboxComments(false);
            setLightboxGroup(group);
            setLightboxIndex(0);
          }}
          clickMode={addPointMode}
          styleUrl={getMapStyle()}
          tint={toneOf(coverTone, trip?.color)}
          // Shown whenever this trip is the one being tracked, so you can see
          // yourself move on its map.
          // Not on a trip you are only watching: your own blue dot at home,
          // hundreds of kilometres off somebody else's route, is noise.
          currentLocation={canEdit && (liveTracking || tripActive) ? currentLoc : null}
          liveFixes={liveFixes}
          selfUserId={user?.id}
          onReady={(api) => {
            mapApiRef.current = api;
            // Folded on a phone, all but the top of the canvas is hidden; the
            // first framing has to know that already.
            if (window.matchMedia('(max-width: 900px)').matches) {
              api.setHiddenBottom(stableViewportHeight() * (1 - MAP_FOLDED));
            }
          }}
        />

        {/* Phone, timeline: the folded map is a map like any other, to move
            around with a finger. It was one big button that opened the map
            out, which left no way to look around in it; opening it out is the
            corner button, or pulling its bottom edge down. */}
        {tab === 'timeline' && !mapFull && (
          <>
            <MapGrab
              edge
              panelRef={mapPanelRef}
              shiftRef={mapShiftRef}
              onOpen={() => setMapFull(true)}
            />
            <button
              type="button"
              className="map-expand"
              aria-label={t('trip.map.expand')}
              title={t('trip.map.expand')}
              onClick={() => setMapFull(true)}
            >
              <Icon name="frame" size={19} />
            </button>
          </>
        )}

        {/* Where you are, in the corner nearest your thumb.
            This was a "LIVE" pill across the top of the map, which said little
            the recording dot on the map did not already say and took a strip
            of the picture to say it. What was worth keeping is the tap: put
            the map back on me. So it is a button now, and its own colour is
            the rest of the message — green once a real fix has come in, grey
            while the first one is still on its way. */}
        {showLocate && (
          <button
            type="button"
            className={`map-locate ${currentLoc ? 'has-fix' : ''}`}
            onClick={() =>
              currentLoc && mapApiRef.current?.flyTo(currentLoc.lng, currentLoc.lat, 13)
            }
            aria-label={t('trip.map.locate')}
            title={t('trip.map.locate')}
          >
            <Icon name="locate" size={20} />
          </button>
        )}

        {/* Bottom left: which day the map is showing, and a word when the
            photos have been switched off. */}
        <div className="map-bottom-left">
          <DayFilter
            days={days}
            value={day}
            onChange={setDay}
            placeOf={placeOfDay}
            tripStart={trip?.startDate}
          />

        {/* Nothing else is pinned to the map any more: whose route and whose
            photos are on it is a choice you make once, and it lives in the map
            settings rather than permanently over the map. What does belong
            here is a word when the photos are switched off, because an empty
            map is otherwise indistinguishable from a broken one. */}
        {photosOffShown && (
          <button
            type="button"
            className={`map-photos-off ${photosOffLeaving ? 'leaving' : ''}`}
            onClick={() => setLayersOpen(true)}
          >
            <Icon name="camera" size={13} />
            {t('trip.map.photosOff')}
          </button>
        )}
        </div>

        {pendingPoint && (
          <div className="add-point-panel card">
            <strong>{t('trip.trackEdit.addPoint')}</strong>
            <span className="muted">
              {pendingPoint.lat.toFixed(5)}, {pendingPoint.lng.toFixed(5)}
            </span>
            <div className="field">
              <label htmlFor="pt-time">{t('trip.point.time')}</label>
              <input
                id="pt-time"
                type="datetime-local"
                value={pointTime}
                onChange={(e) => setPointTime(e.target.value)}
              />
            </div>
            <div className="add-point-actions">
              <button className="btn btn-ghost" onClick={() => setPendingPoint(null)}>
                {t('common.cancel')}
              </button>
              <button className="btn btn-primary" onClick={savePoint} disabled={!pointTime}>
                {t('common.save')}
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Laptop only: drag to share the width between map and timeline. */}
      <SideResizer host={scrollRef} />

      <aside className="trip-side" ref={sideRef}>

        {/* Portalled out of the side column on purpose: that column sets its
            own z-index, which makes it a stacking context, and no z-index
            inside it can beat the map panel above. */}
        {/* Not while a sheet is up: it is fixed to the viewport, so it floated
            over the sheet's scrim instead of with the page it belongs to. */}
        {/* Timeline only: the planner is a form and a map, not a long list to
            climb back out of, and the button sat over its controls. */}
        {backTopShown &&
          tab === 'timeline' &&
          !mapFull &&
          !peopleOpen &&
          !layersOpen &&
          createPortal(
          <button
            type="button"
            className={`trip-backtop ${backTopClosing ? 'leaving' : ''}`}
            aria-label={t('trip.backToTop')}
            onClick={() => {
              // Long enough for the smooth scroll to land; the camera is set
              // once, at the end, so it actually stays on the whole trip.
              suppressFocus.current = Date.now() + 1200;
              // The grip is for aiming at the middle of a long list; on the way
              // back to the top there is nothing to aim at, and it chasing the
              // list up the screen was only ever in the way.
              window.dispatchEvent(new Event('mms:fastscroll-hide'));
              // Framed again when the page has actually arrived at the top,
              // not on a timer: the timer fired mid-flight, while a strip of
              // the map was still counted as hidden behind the sheet, and the
              // camera pulled back to fit the trip into what was left. The
              // scroll handler does it, and this is how it knows to.
              resetOnTop.current = true;
              scrollRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
              sideRef.current?.scrollTo({ top: 0, behavior: 'smooth' });
            }}
          >
            <Icon name="chevron-down" size={20} />
          </button>,
          document.body,
        )}
        {/* The cover as a card with the name, dates and faces, and the figures
            joined under it in its tone, as on the native apps. */}
        {trip && (
          <TripCover
            key={trip.id}
            trip={trip}
            facts={
              !stats || !stopsLoaded
                ? null
                : resolveFacts(
                    {
                      distanceKm: stats.distanceKm,
                      days: stats.days,
                      stops: countStopPlaces(stops),
                      photoCount: stats.photoCount,
                      travellers: countTravellers(trip.members),
                      countries: stats.countries.length,
                      cityKm: city?.km,
                    },
                    (getTripFacts(tripId ?? '') as FactId[] | null) ?? null,
                  )
            }
            onPeople={() => setPeopleOpen(true)}
            onKm={() => setReachOpen(true)}
          />
        )}
        {trip?.description && <p>{trip.description}</p>}

        {newest.length > 0 && (
          <div className="newest-open">
            <NewestButton
              photos={newest}
              renderFace={(id) => (
                <SmartImage candidates={[`/media/${id}/thumbnail?size=thumbnail`, `/media/${id}/thumbnail`]} eager />
              )}
              onGo={(to) => {
                // From the planner: the timeline first, so its days are there to go to.
                if (tab !== 'timeline') flushSync(() => setTab('timeline'));
                jumpToDay(to);
              }}
            />
          </div>
        )}

        <div className="side-tabs" role="tablist" data-tab={tab}>
          {/* One pill that slides between the two, so switching reads as a
              movement rather than two separate repaints. */}
          <span className="side-tabs-thumb" aria-hidden="true" />
          <button
            className={tab === 'timeline' ? 'active' : ''}
            role="tab"
            aria-selected={tab === 'timeline'}
            onClick={() => setTab('timeline')}
          >
            {t('trip.tab.timeline')}
          </button>
          <button
            className={tab === 'plan' ? 'active' : ''}
            role="tab"
            aria-selected={tab === 'plan'}
            onClick={() => setTab('plan')}
          >
            {canEdit ? t('planner.title') : t('trip.tab.route')}
          </button>
        </div>

        {tab === 'timeline' && mediaFailed && media.length === 0 && (
          <div className="plan-empty">
            <p className="error-text">{t('trip.timeline.loadFailed')}</p>
            <button className="btn btn-primary" onClick={loadData}>
              {t('planner.retry')}
            </button>
          </div>
        )}
        {tab === 'timeline' ? (
          <Timeline
            media={visibleMedia}
            unread={mediaFailed && media.length === 0}
            visibleUsers={visibleUsers}
            showOwner={(trip?.members.length ?? 0) > 1}
            onPhotoClick={(item) => {
              setLightboxGroup(null);
              setLightboxComments(false);
              setLightboxIndex(visibleMedia.indexOf(item));
            }}
            commentCounts={grouped.byMedia}
            dayComments={commentsAdapter}
            reactionSummary={reactions.summary}
            onCommentsClick={(item) => {
              setLightboxGroup(null);
              setLightboxComments(true);
              setLightboxIndex(visibleMedia.indexOf(item));
            }}
            notes={notes}
            canEditNotes={canEdit}
            emptyOwnerName={
              canEdit
                ? null
                : trip?.members.find((m) => m.userId === trip.ownerId)?.user.displayName ?? null
            }
            ownUserId={user?.id}
            onSaveNote={saveNote}
            onDeleteNote={deleteNote}
            stops={stops.map((s) => ({
              name: s.name,
              countryCode: s.countryCode,
              latitude: s.latitude,
              longitude: s.longitude,
              arrivalDate: s.arrivalDate,
              departureDate: s.departureDate,
              parentStopId: s.parentStopId,
              coverMediaId: s.coverMediaId,
            }))}
          />
        ) : !stopsLoaded ? null : stopsFailed && stops.length === 0 ? (
          // Until the stops are in, no planner that looks empty and invites a fresh start.
          <div className="plan-empty">
            <p className="error-text">{t('planner.loadFailed')}</p>
            <button className="btn btn-primary" onClick={loadData}>
              {t('planner.retry')}
            </button>
          </div>
        ) : (
          <TripPlanner
            tripId={tripId!}
            trip={trip}
            stops={stops}
            onStopsChange={setStops}
            onChanged={loadData}
            pickedCoords={planPick}
            onPickConsumed={() => setPlanPick(null)}
            onFlyTo={(lng, lat) => mapApiRef.current?.flyTo(lng, lat)}
            readOnly={!canEdit}
            media={media}
            onDrawTrain={(leg) => {
              trainGapRef.current = leg.at;
              trainPrefillRef.current = { from: leg.from, to: leg.to };
              setTrainOpen(true);
            }}
          />
        )}
      </aside>

      {layersShown && trip && (
        <MapLayersSheet
          members={shownMembers.length > 0 ? shownMembers : trip.members}
          routeUsers={visibleUsers}
          photoUsers={photoUsers}
          liveFixes={liveFixes}
          liveTick={liveTick}
          ownUserId={user?.id}
          onToggleRoute={toggleUser}
          onTogglePhoto={togglePhotoUser}
          onAllPhotos={(on, lit) => {
            if (lit) {
              // Second tap on the lit one: back to the choice before it.
              if (photosBeforeAll.current) setAllPhotoUsers(photosBeforeAll.current);
              photosBeforeAll.current = null;
              return;
            }
            photosBeforeAll.current = [...photoUsers];
            setAllPhotoUsers(
              on ? (shownMembers.length > 0 ? shownMembers : trip.members).map((m) => m.userId) : [],
            );
          }}
          canUndoAll={photosBeforeAll.current !== null}
          onClose={() => setLayersOpen(false)}
          closing={layersClosing}
        />
      )}

      {trainShown && (
        <TrainRouteSheet
          prefill={trainPrefillRef.current}
          onDraw={async (from: Station, to: Station) => {
            const gap = trainGapRef.current;
            if (!tripId || !gap) return;
            await api(`/trips/${tripId}/route-fill/train`, {
              method: 'POST',
              body: {
                lng: gap.lng,
                lat: gap.lat,
                from: { lng: from.longitude, lat: from.latitude },
                to: { lng: to.longitude, lat: to.latitude },
              },
            });
            setTrainOpen(false);
            reloadRoutes();
          }}
          onClose={() => setTrainOpen(false)}
          closing={trainClosing}
        />
      )}

      {/* How far the trip would have gone in one straight line. It brings its own history entry and slides itself
          out, and tells this page when it is gone; the trip page stays mounted underneath. */}
      {reachOpen && trip && stats && (
        <Suspense fallback={null}>
          <ReachPage
            trip={trip}
            coords={reachCoords}
            km={stats.distanceKm}
            city={city ?? undefined}
            onClose={() => setReachOpen(false)}
          />
        </Suspense>
      )}

      {peopleOpen && trip && (
        <div
          className={`people-sheet-backdrop ${peopleClosing ? 'closing' : ''}`}
          onClick={closePeople}
        >
          <div
            className="people-sheet card"
            ref={peopleSheet.ref}
            onClick={(e) => e.stopPropagation()}
            {...peopleSheet.handlers}
          >
            <div className="people-sheet-head">
              <h2>{t('trip.people')}</h2>
              <button
                className="people-sheet-close"
                aria-label={t('common.close')}
                onClick={closePeople}
              >
                <Icon name="close" size={18} />
              </button>
            </div>
            <MembersPanel trip={trip} onChanged={loadData} />
            {/* Companions see the links too, so they can pass one on without
                asking the owner to send it again. Guests get nothing to hand
                out: they were invited to look, not to widen the audience. */}
            {canEdit && tripId && (
              <SharePanel tripId={tripId} ownerView={trip.ownerId === user?.id} />
            )}
            {/* Made from what this page already has in hand: the route, the
                stops and the photos. */}
            <SummaryPanel trip={trip} stops={stops} media={media} routes={routes} />
            {/* The other thing people want from a finished trip: all of it, in
                order, on paper. */}
            <PhotoBook trip={trip} stops={stops} media={media} notes={notes} />
            {/* Somebody put you on this trip; the way back off it belongs here,
                where the rest of "who is on this trip" lives. */}
            {trip.ownerId !== user?.id && (
              <button type="button" className="btn btn-danger people-leave" onClick={leaveTrip}>
                {t('trip.leave')}
              </button>
            )}
          </div>
        </div>
      )}

      {/* A trip of three months is a very long timeline; the grip throws it
          around by the day instead of by the flick. */}
      {/* The grip labels itself with the day it is over, which it reads off the
          timeline. On the routeplanner there is no timeline for it to read. */}
      {tab === 'timeline' && (
        <FastScroll page={scrollRef} side={sideRef} topOffset={mapTopOffset} armed={fastArmed} />
      )}

      {lightboxIndex !== null && (
        <Lightbox
          items={lightboxItems}
          index={lightboxIndex}
          onClose={() => {
            setLightboxIndex(null);
            setLightboxGroup(null);
          }}
          onNavigate={setLightboxIndex}
          comments={commentsAdapter}
          startWithComments={lightboxComments}
          reactions={reactions}
          stories={stories}
          coverTripId={trip?.ownerId === user?.id ? tripId : undefined}
          onCoverSet={loadData}
          stopCoverFor={trip?.ownerId === user?.id ? stopForPhoto : undefined}
          onSetStopCover={setStopCover}
          // Where the trip says this photo was, when the map has no name for
          // the coordinate it was given.
          placeFallbackFor={(item) => stopForPhoto(item)?.name ?? null}
        />
      )}

      {pointsOpen && tripId && (
        <TrackPointsEditor
          tripId={tripId}
          onClose={() => {
            setPointsOpen(false);
            // Points may have been dragged, added or removed — redraw the line.
            reloadRoutes();
          }}
        />
      )}
    </main>
  );
}

/**
 * Which planned leg the press landed on.
 *
 * A leg belongs to the stop it arrives at, so this returns that stop: the line
 * runs from the stop before it. Only route stops count (a day trip is a spur,
 * not a leg), and only within a sensible distance of the line itself, so a
 * press in the middle of the sea offers nothing.
 */
function nearestLeg(
  stops: PlannedStop[],
  at: { lng: number; lat: number },
): PlannedStop | null {
  const route = stops.filter((s) => !s.parentStopId);
  let best: { stop: PlannedStop; d: number } | null = null;
  for (let i = 1; i < route.length; i++) {
    const from = route[i - 1]!;
    const to = route[i]!;
    if (from.latitude === null || from.longitude === null) continue;
    if (to.latitude === null || to.longitude === null) continue;
    const d = pointToSegmentKm(
      [at.lng, at.lat],
      [from.longitude, from.latitude],
      [to.longitude, to.latitude],
    );
    if (!best || d < best.d) best = { stop: to, d };
  }
  // Generous, because a press lands wherever your thumb is, but not so wide
  // that any press on the map claims the nearest leg on the other side of it.
  return best && best.d <= 80 ? best.stop : null;
}

/** Distance from a point to a segment, in kilometres (flat approximation). */
function pointToSegmentKm(
  p: [number, number],
  a: [number, number],
  b: [number, number],
): number {
  const ky = 110.57;
  const kx = 111.32 * Math.cos(((a[1] + b[1]) / 2) * (Math.PI / 180));
  const px = p[0] * kx;
  const py = p[1] * ky;
  const ax = a[0] * kx;
  const ay = a[1] * ky;
  const dx = b[0] * kx - ax;
  const dy = b[1] * ky - ay;
  const len2 = dx * dx + dy * dy;
  if (len2 === 0) return Math.hypot(px - ax, py - ay);
  const t = Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len2));
  return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
}

/** Default manual-point time: midday on the trip's first day, or now. */
function defaultPointTime(trip: Trip | null): string {
  const base = trip ? new Date(trip.startDate) : new Date();
  base.setHours(12, 0, 0, 0);
  return base.toISOString().slice(0, 16);
}

/** Everything one day covers on the map: its route and its photos. */
function dayCoords(routes: RouteCollection | null, media: MediaItem[], day: string): [number, number][] {
  const coords: [number, number][] = [];
  for (const feature of routes?.features ?? []) {
    for (const point of feature.geometry.coordinates as [number, number][]) {
      coords.push(point);
    }
  }
  for (const item of media) {
    if (photoDay(item) !== day) continue;
    if (item.latitude === null || item.longitude === null) continue;
    coords.push([item.longitude, item.latitude]);
  }
  return coords;
}

/** How much of a phone's screen the folded map takes, and the least it shrinks to. */
const MAP_FOLDED = 0.4;
const MAP_FOLDED_MIN = 0.24;
/** How long opening the map out or folding it back takes (matches the CSS). */
const MAP_OPEN_MS = 360;

/** While the map is opened out, a back gesture folds it up instead of leaving. */
/**
 * The grip on the folded map's bottom edge, a pill in the middle of it.
 *
 * Pulled down, the edge comes along with the finger; let go far enough and
 * the map opens over the screen, short of that it springs back. A tap opens
 * it too. It sits on the map, so it works however far the page has folded
 * the map away.
 */
function MapGrab({
  panelRef,
  onOpen,
}: {
  edge?: boolean;
  panelRef: React.RefObject<HTMLDivElement | null>;
  shiftRef: React.RefObject<number>;
  onOpen: () => void;
}) {
  const drag = useRef<{ y: number; h: number } | null>(null);

  const release = (open: boolean) => {
    const panel = panelRef.current;
    const from = drag.current;
    drag.current = null;
    if (!panel || !from) return;
    panel.style.transition = '';
    if (open) {
      onOpen();
      // Let go of the height a frame later, once the page is opening the map
      // out: the panel then grows on from where the finger left it.
      requestAnimationFrame(() => (panel.style.height = ''));
    } else {
      panel.style.transition = 'height 0.3s var(--ease)';
      panel.style.height = `${from.h}px`;
      window.setTimeout(() => {
        panel.style.transition = '';
        panel.style.height = '';
      }, 320);
    }
  };

  return (
    <button
      type="button"
      className="map-edge-grab"
      aria-label={t('trip.map.expand')}
      onPointerDown={(e) => {
        const panel = panelRef.current;
        if (!panel) return;
        e.stopPropagation();
        drag.current = { y: e.clientY, h: panel.offsetHeight };
        e.currentTarget.setPointerCapture(e.pointerId);
      }}
      onPointerMove={(e) => {
        const panel = panelRef.current;
        const from = drag.current;
        if (!panel || !from) return;
        const dy = Math.max(0, e.clientY - from.y);
        panel.style.transition = 'none';
        panel.style.height = `${from.h + dy}px`;
      }}
      onPointerUp={(e) => {
        const dy = drag.current ? e.clientY - drag.current.y : 0;
        release(dy > 60 || Math.abs(dy) < 6);
      }}
      onPointerCancel={() => release(false)}
    >
      <span />
    </button>
  );
}

function MapFullBack({ onBack }: { onBack: () => void }) {
  useBackToClose('mmsMapFull', onBack);
  return null;
}

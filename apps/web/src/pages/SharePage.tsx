import maplibregl, { LngLatBounds, Map as MapLibreMap } from '../lib/mapgl';
import { FormEvent, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useParams } from 'react-router-dom';
import type { MediaItem, PhotoComment, RouteCollection } from '../api/types';
import type { PlannedStop } from '../lib/arc';
import { ArcOverlay, createArcOverlay, drawPlannedStops, groundRuns } from '../lib/mapRoute';
import { PhotoLayer } from '../lib/photoGroups';
import { formatDate, formatDates, formatPhotoDay, routeColors } from '../lib/colors';
import { getMapStyle, getMapStyleId, resolvedTheme } from '../lib/prefs';
import { tintGround } from '../lib/mapTint';
import { localLabels } from '../lib/mapLabels';
import { useCoverToneState } from '../lib/coverTone';
import { coverVars, toneOf } from '../lib/vibe';
import { FastScroll } from '../components/FastScroll';
import { useExit } from '../lib/useExit';
import { Icon } from '../components/Icon';
import { DayNote, TripNote } from '../components/DayNote';
import { Lightbox } from '../components/Lightbox';
import {
  CommentFlag,
  groupComments,
  type PhotoCommentsAdapter,
  rememberedCommentName,
} from '../components/PhotoComments';
import { StoryFlag } from '../components/PhotoStory';
import { reactorKey, ReactionBadge, type ReactionsView, useReactions } from '../components/PhotoReactions';
import { LogoMark } from '../components/Logo';
import { PhotoGrid } from '../components/PhotoGrid';
import { GRID_ZOOM_PREVIEW, useGridZoom } from '../lib/gridZoom';
import { jumpToDay, StopJump } from '../components/StopJump';
import { SharedCover } from '../components/TripCover';
import { NewestButton } from '../components/NewestButton';
import { newSince, useSeenBefore } from '../lib/newestSeen';
import { AppInvite, OpenInApp, ShareNow, tripIsOn, type NowPlace } from '../components/ShareExtras';
import { WeatherBadge } from '../components/WeatherBadge';
import { countTravellers, resolveFacts } from '../lib/tripFacts';
import '../components/timeline.css'; // the shared timeline IS the app's timeline
import '../components/tripmap.css'; // photo markers on the shared map
import './share-page.css';
import { Flag } from '../components/Flag';
import { getLang, t } from '../i18n';
import { tr } from '../i18n/rich';
import { photoDay } from '../lib/photoDay';
import { shareGet } from '../lib/shareFetch';
import { setRelayShareToken } from '../lib/viaServer';

interface SharedTrip {
  title: string;
  description: string | null;
  startDate: string;
  endDate: string;
  /** `role` is missing from servers before guests were left out of the count. */
  members: { userId: string; role?: string; user: { displayName: string } }[];
  resolvedCoverId: string | null;
  /** The trip's own colour, for a nearly grey cover; missing from servers before 2026-12. */
  color?: string | null;
  stats: {
    distanceKm: number;
    countries: string[];
    days: number;
    photoCount: number;
    stops: number;
  };
}

const LEG_NAMES = new Set(['Heenreis', 'Terugreis', 'Heenvlucht', 'Terugvlucht']);

/**
 * A stop, exactly as the app knows one.
 *
 * The shared page draws the plan with the app's own code now, and that code
 * wants a whole stop — its travel mode, its airports, whether it is a day trip
 * — not the handful of fields the timeline happened to need.
 */
type SharedStop = PlannedStop;

type SharedMedia = Omit<MediaItem, 'immichAssetId'>;

/** Read-only public trip view behind an unguessable slug (+ optional password). */
export function SharePage() {
  const { slug } = useParams<{ slug: string }>();
  const [needsPassword, setNeedsPassword] = useState(false);
  const [title, setTitle] = useState('');
  const [password, setPassword] = useState('');
  const [token, setToken] = useState<string | null>(sessionStorage.getItem(`mms.share.${slug}`));
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!slug || token) return;
    // Also runs again when the token is dropped (see `expired` below).
    fetch(`/api/share/${slug}/info`)
      .then((res) => (res.ok ? res.json() : Promise.reject(new Error(t('share.page.gone')))))
      .then((info: { title: string; hasPassword: boolean }) => {
        setTitle(info.title);
        if (info.hasPassword) setNeedsPassword(true);
        else void unlock();
      })
      .catch((err: Error) => setError(err.message));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [slug, token]);

  async function unlock(event?: FormEvent) {
    event?.preventDefault();
    setError(null);
    try {
      const res = await fetch(`/api/share/${slug}/session`, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify(password ? { password } : {}),
      });
      if (!res.ok) {
        setError(res.status === 401 ? t('share.page.wrongPassword') : t('share.page.openFailed'));
        return;
      }
      const data = (await res.json()) as { token: string };
      sessionStorage.setItem(`mms.share.${slug}`, data.token);
      setToken(data.token);
    } catch {
      // No connection: say so on the form instead of doing nothing.
      setError(t('share.page.openFailed'));
    }
  }

  // The weather on this page is asked through the trip's own server with this visitor's link token.
  useEffect(() => {
    setRelayShareToken(token);
    return () => setRelayShareToken(null);
  }, [token]);

  /** The stored visitor token stopped working: forget it and ask again. */
  const expired = useCallback(() => {
    sessionStorage.removeItem(`mms.share.${slug}`);
    setToken(null);
  }, [slug]);

  // With the password form up, an error (a wrong password) belongs on the form.
  if (error && !token && !needsPassword) {
    return (
      <div className="share-gate">
        <div className="share-gate-inner">
          <span className="share-gate-brand">
            <LogoMark size={38} />
            MarkMySteps
          </span>
          <h1>{t('share.page.notWorking')}</h1>
          <p className="muted">{error}</p>
        </div>
      </div>
    );
  }

  // Opening a link without a password: the page's own top bar while it opens, so the page comes in under it in one
  // go instead of a loading screen first.
  if (!token && !needsPassword) {
    return (
      <div className="share-view waiting">
        <ShareTopbar />
      </div>
    );
  }

  if (!token) {
    return (
      <div className="share-gate">
        <div className="share-gate-inner">
          <span className="share-gate-brand">
            <LogoMark size={38} />
            MarkMySteps
          </span>
          <h1>{title || t('share.page.sharedTrip')}</h1>
          {needsPassword ? (
            <form className="card share-gate-card" onSubmit={unlock}>
              <p className="muted">{t('share.page.protected')}</p>
              <div className="field">
                <label htmlFor="sp-pw">{t('share.link.password')}</label>
                <input
                  id="sp-pw"
                  type="password"
                  autoFocus
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
              </div>
              {error && <p className="error-text">{error}</p>}
              <button className="btn btn-primary">{t('share.page.view')}</button>
            </form>
          ) : null}
        </div>
      </div>
    );
  }

  return <SharedTripView key={slug} slug={slug!} token={token} onExpired={expired} />;
}

/** The brand and "Open in de app", the same while the page opens as once it is there. */
function ShareTopbar({ onOpen }: { onOpen?: () => void }) {
  return (
    <header className="share-topbar">
      <span className="share-brand">
        <LogoMark size={26} />
        MarkMySteps
      </span>
      <OpenInApp onOpen={onOpen ?? (() => undefined)} />
    </header>
  );
}

/** How long the page waits for its cover, its colour and its map once the trip is in, before it shows anyway. */
const SETTLE_CAP_MS = 1500;
/** How long it waits for the route on top of that: a long track can take a while, and the line can come in later. */
const ROUTE_GRACE_MS = 800;
/** And how long at all, should the trip itself be slow to come. */
const OPEN_CAP_MS = 4000;

/** One entry per day with photos — the same shape the app's timeline uses. */
interface DayEntry {
  date: string;
  items: SharedMedia[];
  place: string | null;
  flag: string | null;
  lat: number | null;
  lon: number | null;
}

function SharedTripView({
  slug,
  token,
  onExpired,
}: {
  slug: string;
  token: string;
  onExpired: () => void;
}) {
  const [trip, setTrip] = useState<SharedTrip | null>(null);
  const [stops, setStops] = useState<SharedStop[]>([]);
  const [media, setMedia] = useState<SharedMedia[]>([]);
  const [notes, setNotes] = useState<TripNote[]>([]);
  const [routes, setRoutes] = useState<RouteCollection | null>(null);
  /** Trip, places, photos and stories are in (or failed): the page has what it shows. */
  const [loaded, setLoaded] = useState(false);
  /** The route is in (or failed), or the page stopped waiting for it. */
  const [routeIn, setRouteIn] = useState(false);
  const [routeWaited, setRouteWaited] = useState(false);
  /** The map has been put on the trip once; later data only moves it if it never was. */
  const fittedRef = useRef(false);
  const [mapReady, setMapReady] = useState(false);
  /** The map stands on the trip with its tiles in. */
  const [mapSettled, setMapSettled] = useState(false);
  /** The cover picture that has been loaded and decoded. */
  const [coverDone, setCoverDone] = useState<string | null>(null);
  /**
   * The page is shown. Until then it is laid out but invisible, so the figures, the cover, its colour, the map and
   * the rows under it come in at once instead of one by one (Mark: the figures came in a moment after the rest).
   */
  const [revealed, setRevealed] = useState(false);
  const revealedRef = useRef(false);
  revealedRef.current = revealed;
  /** Fading in, the moment after it is shown. */
  const [revealing, setRevealing] = useState(false);
  /** The frame the whole trip was given, for the recentre button. */
  const homeBoundsRef = useRef<LngLatBounds | null>(null);
  const [atTop, setAtTop] = useState(true);
  const [fresh, setFresh] = useState<{ count: number; day: string } | null>(null);
  /** The newest photo seen on the visit before this one; null on a first visit. */
  const seenBefore = useSeenBefore(`mms.share.seen.${slug}`);
  const [freshOpen, setFreshOpen] = useState(false);
  const [freshShown, freshClosing] = useExit(freshOpen, 220);
  const [lightboxIndex, setLightboxIndex] = useState<number | null>(null);
  /** Opened from a photo's comment flag: straight onto the conversation. */
  const [lightboxComments, setLightboxComments] = useState(false);
  const [lightboxReactions, setLightboxReactions] = useState(false);
  /** The sheet with the app: from "Open in de app", or once by itself on a phone. */
  const [invite, setInvite] = useState(false);
  const [comments, setComments] = useState<PhotoComment[]>([]);
  const mapContainerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<MapLibreMap | null>(null);
  const arcsRef = useRef<ArcOverlay | null>(null);

  // Thumbnails go through plain <img> tags: the token rides along as a query
  // parameter so the browser can lazy-load and cache them itself.
  //
  // The grid asks for the small rendition. It used to take the ~1440px preview
  // of every photo and paint it into a 100px box, which is why a trip with a
  // few hundred pictures took an age to settle and stuttered while it did.
  const thumb = useCallback(
    (id: string, size: 'thumbnail' | 'preview' | 'original' = 'thumbnail') =>
      `/api/share/${slug}/media/${id}/thumbnail?size=${size}&t=${encodeURIComponent(token)}`,
    [slug, token],
  );
  // Pinched in far enough, the small rendition is a blur at the size it is shown.
  const gridSize = useGridZoom() >= GRID_ZOOM_PREVIEW ? 'preview' : 'thumbnail';
  const videoSrc = useCallback(
    (id: string) => `/api/share/${slug}/media/${id}/video?t=${encodeURIComponent(token)}`,
    [slug, token],
  );

  // Stable chronological order — the timeline and the viewer share these indices.
  const orderedMedia = useMemo(
    () => [...media].sort((a, b) => a.takenAt.localeCompare(b.takenAt)),
    [media],
  );
  const indexOf = useMemo(() => {
    const map = new Map<string, number>();
    orderedMedia.forEach((m, i) => map.set(m.id, i));
    return map;
  }, [orderedMedia]);

  // The viewer is the app's, and it takes app media. A share link deliberately
  // never learns the Immich asset ids behind the photos, and it has no use for
  // them either: the field is there to be shaped like a MediaItem.
  const lightboxItems = useMemo<MediaItem[]>(
    () => orderedMedia.map((m) => ({ ...m, immichAssetId: '' })),
    [orderedMedia],
  );

  const grouped = useMemo(() => groupComments(comments), [comments]);

  // Likes need no account: this browser's own random key is who a visitor is.
  const [reactor] = useState(reactorKey);
  const putReaction = useCallback(
    async (target: string, kind: string | null) => {
      // A comment is `c:<id>`, anything else is a photo.
      const path = target.startsWith('c:') ? `comments/${target.slice(2)}` : `media/${target}`;
      const res = await fetch(`/api/share/${slug}/${path}/reaction`, {
        method: 'PUT',
        headers: { 'content-type': 'application/json', 'x-share-token': token, 'x-reactor': reactor },
        // Under the name this visitor gave for a comment, when there is one, so the travellers see who it was.
        body: JSON.stringify({ kind, name: rememberedCommentName() || undefined }),
      });
      if (!res.ok) throw new Error(String(res.status));
    },
    [slug, token, reactor],
  );
  const reactions = useReactions(
    () =>
      fetch(`/api/share/${slug}/reactions`, {
        headers: { 'x-share-token': token, 'x-reactor': reactor },
      }).then((res) =>
        res.ok ? (res.json() as Promise<ReactionsView>) : Promise.reject(new Error(String(res.status))),
      ),
    putReaction,
  );

  // Visitors have no account: they comment under the name they type.
  const commentsAdapter = useMemo<PhotoCommentsAdapter>(
    () => ({
      list: grouped.list,
      askName: true,
      reactions,
      post: async (target, body, name) => {
        const path = 'mediaId' in target ? `media/${target.mediaId}` : `days/${target.day}`;
        const res = await fetch(`/api/share/${slug}/${path}/comments`, {
          method: 'POST',
          headers: { 'content-type': 'application/json', 'x-share-token': token },
          body: JSON.stringify({ name, body }),
        });
        if (!res.ok) throw new Error(String(res.status));
        const added = (await res.json()) as PhotoComment;
        setComments((list) => [...list, added]);
      },
    }),
    [grouped, slug, token, reactions],
  );

  const openPhoto = (id: string, withComments = false, withReactions = false) => {
    setLightboxComments(withComments);
    setLightboxReactions(withReactions);
    setLightboxIndex(indexOf.get(id) ?? 0);
  };

  useEffect(() => {
    const get = <T,>(path: string): Promise<T> => shareGet<T>(slug, token, path, onExpired);
    // What the page shows; it waits for all of it (see `revealed`), the route only a moment. The comments are only
    // read in the viewer.
    void Promise.allSettled([
      get<SharedTrip>('trip').then(setTrip),
      get<SharedStop[]>('stops').then(setStops),
      get<SharedMedia[]>('media').then(setMedia),
      get<TripNote[]>('notes').then(setNotes),
    ]).then(() => setLoaded(true));
    get<RouteCollection>('route')
      .then(setRoutes)
      .catch(() => undefined)
      .finally(() => setRouteIn(true));
    get<PhotoComment[]>('comments').then(setComments).catch(() => undefined);

    if (!mapContainerRef.current || mapRef.current) return;
    const container = mapContainerRef.current;
    const map = new maplibregl.Map({
      container,
      style: getMapStyle(),
      center: [4.9, 52.37],
      zoom: 3,
      attributionControl: { compact: true },
      /*
       * The page scrolls, and the map is a panel in the middle of it. A thumb
       * dragged upwards over that panel was panning the map instead of the
       * page, so reading the trip meant fighting it. Two fingers move the map
       * now, one finger scrolls past it, and MapLibre says so on the map the
       * moment somebody tries with one.
       */
      cooperativeGestures: true,
      locale: {
        'CooperativeGesturesHandler.MobileHelpText': t('share.page.twoFingers'),
        'CooperativeGesturesHandler.WindowsHelpText': t('share.page.ctrlScroll'),
        'CooperativeGesturesHandler.MacHelpText': t('share.page.cmdScroll'),
      },
    });
    mapRef.current = map;
    // Place names in the reader's language, as in the app; again after a style swap.
    map.on('style.load', () => localLabels(map, getLang()));
    // The flights are painted over the map rather than onto it, by the same
    // overlay the app's map uses.
    const overlay = createArcOverlay(map, container);
    arcsRef.current = overlay;
    const onLoad = () => setMapReady(true);
    if (map.isStyleLoaded()) setMapReady(true);
    else map.once('load', onLoad);
    // Folded shut, like the app's map: a compact attribution control still
    // starts expanded, and "Imagery © Esri" over the corner of the picture is
    // not what anybody opened the link for. The ⓘ stays.
    map.once('idle', () =>
      container.querySelector('.maplibregl-ctrl-attrib')?.classList.remove('maplibregl-compact-show'),
    );

    return () => {
      overlay.destroy();
      arcsRef.current = null;
      map.remove();
      mapRef.current = null;
      setMapReady(false);
    };
  }, [slug, token, onExpired]);

  /**
   * The route, drawn the way the app draws it.
   *
   * The recorded line cut at every long jump, a dashed line over each gap (a
   * bow only where the plan says a flight), and the plan itself underneath: a
   * pin per place, a line to each one nothing recorded, dashed where the day
   * is still to come. It used to be one line layer over the raw track, and
   * everything else was simply missing.
   */
  // Whose line wears the trip's colour, as in the apps: the organiser's when they recorded one, else the first
  // line there is (Mark: the map had someone's own purple instead of the trip's colour).
  const ownerId = trip?.members.find((m) => m.role === 'OWNER')?.userId ?? null;
  const primary = useMemo(() => {
    const ids = routes?.features.map((f) => f.properties.userId) ?? [];
    return ownerId && ids.includes(ownerId) ? ownerId : (ids[0] ?? ownerId);
  }, [routes, ownerId]);
  const lineColor = useMemo(() => routeColors(trip?.color, primary, resolvedTheme() === 'dark'), [trip?.color, primary]);
  const lineColorRef = useRef(lineColor);
  lineColorRef.current = lineColor;

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !mapReady) return;

    const bounds = new LngLatBounds();
    let hasPoints = false;

    for (const layerId of map.getLayersOrder().filter((l) => l.startsWith('share-route-'))) {
      map.removeLayer(layerId);
    }
    for (const sourceId of Object.keys(map.getStyle().sources).filter((s) =>
      s.startsWith('share-route-'),
    )) {
      map.removeSource(sourceId);
    }

    // Everything that actually happened, for a planned leg to be measured
    // against: the tracked fixes and the places photos were taken.
    const realPoints: [number, number][] = [];

    for (const feature of routes?.features ?? []) {
      const { userId } = feature.properties;
      const id = `share-route-${userId}`;
      const { ground, gaps, flights, trimmed } = groundRuns(
        feature.geometry.coordinates as [number, number][],
        stops,
      );
      realPoints.push(...trimmed);
      map.addSource(id, {
        type: 'geojson',
        data: {
          type: 'Feature',
          geometry: { type: 'MultiLineString', coordinates: ground },
          properties: {},
        },
      });
      map.addLayer({
        id: `${id}-line`,
        type: 'line',
        source: id,
        paint: { 'line-color': lineColor(userId), 'line-width': 3 },
        layout: { 'line-cap': 'round', 'line-join': 'round' },
      });
      if (gaps.length > 0) {
        const fid = `${id}-gaps`;
        map.addSource(fid, {
          type: 'geojson',
          data: {
            type: 'Feature',
            geometry: { type: 'MultiLineString', coordinates: gaps },
            properties: {},
          },
        });
        map.addLayer({
          id: `${fid}-line`,
          type: 'line',
          source: fid,
          // Drawn like the line either side of it: a journey that happened is
          // solid, whether or not the tracker was awake for it. Dashes are for
          // what is still to come.
          paint: { 'line-color': lineColor(userId), 'line-width': 3 },
          layout: { 'line-cap': 'round', 'line-join': 'round' },
        });
      }
      if (flights.length > 0) {
        const fid = `${id}-flights`;
        map.addSource(fid, {
          type: 'geojson',
          data: {
            type: 'Feature',
            geometry: { type: 'MultiLineString', coordinates: flights },
            properties: {},
          },
        });
        map.addLayer({
          id: `${fid}-line`,
          type: 'line',
          source: fid,
          // Dashed, and grey: the arc is drawn, not recorded.
          paint: { 'line-color': '#8a94a3', 'line-width': 2, 'line-dasharray': [1.4, 2.6] },
          layout: { 'line-cap': 'round' },
        });
      }
      for (const coordinate of trimmed) {
        bounds.extend(coordinate);
        hasPoints = true;
      }
    }

    for (const item of media) {
      if (item.latitude === null || item.longitude === null) continue;
      realPoints.push([item.longitude, item.latitude]);
    }

    // The traveller's own colour where there is a track to join up with, beige
    // where the trip is still only a plan.
    const firstUser = routes?.features[0]?.properties.userId;
    const gapColour = realPoints.length > 0 && firstUser ? lineColor(firstUser) : '#ffc46b';

    let markers: maplibregl.Marker[] = [];
    try {
      const drawn = drawPlannedStops(map, { stops, realPoints, gapColour });
      markers = drawn.markers;
      arcsRef.current?.setTracks(drawn.tracks);
    } catch {
      // A style mid-swap refuses a new source; a missing line until the next
      // change beats taking the page down with it.
    }

    for (const stop of stops) {
      if (stop.latitude === null || stop.longitude === null) continue;
      bounds.extend([stop.longitude, stop.latitude]);
      hasPoints = true;
    }
    if (hasPoints) {
      // Kept, so the button in the corner can put the map back exactly here
      // after you have wandered off across it.
      homeBoundsRef.current = bounds;
      // Straight there while the page is still opening, so it opens on the trip. Once it is shown, a route that comes
      // in later only moves the map when nothing had put it on the trip yet (the button in the corner knows the new
      // frame either way).
      if (!revealedRef.current || !fittedRef.current) {
        map.fitBounds(bounds, { padding: 70, maxZoom: 12, duration: revealedRef.current ? 800 : 0 });
        fittedRef.current = true;
      }
    }

    return () => {
      for (const marker of markers) marker.remove();
    };
  }, [mapReady, routes, stops, media, lineColor]);

  // Once everything is in and the map stands on the trip: when its tiles are there too. A repaint makes sure the
  // map says so even when nothing was left to load.
  useEffect(() => {
    const map = mapRef.current;
    if (!map || !mapReady || !loaded) return;
    let gone = false;
    const done = () => {
      if (!gone) setMapSettled(true);
    };
    map.once('idle', done);
    map.triggerRepaint();
    return () => {
      gone = true;
      map.off('idle', done);
    };
  }, [mapReady, loaded]);

  /**
   * Far enough down the page that going back to the top is a journey.
   *
   * The body is the scroller here (`overflow-x: hidden` on it computes its
   * overflow-y to `auto`), so its scroll is what to listen to — the window
   * never hears it.
   */
  useEffect(() => {
    const read = () => setAtTop(scrollTopOf() < 600);
    read();
    window.addEventListener('scroll', read, { passive: true });
    document.body.addEventListener('scroll', read, { passive: true });
    return () => {
      window.removeEventListener('scroll', read);
      document.body.removeEventListener('scroll', read);
    };
  }, []);

  /**
   * "There are new photos since you last looked."
   *
   * A share link is a page people come back to, and the thing they come back
   * for is what has been added. What they saw last time is remembered in their
   * own browser — nothing about a visit is sent anywhere — and anything taken
   * later than that is new.
   */
  useEffect(() => {
    if (orderedMedia.length === 0) return;
    const latest = orderedMedia[orderedMedia.length - 1]!.takenAt;
    const seenKey = `mms.share.seen.${slug}`;
    let seen: string | null = null;
    try {
      seen = localStorage.getItem(seenKey);
    } catch {
      /* a browser with storage switched off simply never says "new" */
    }
    const remember = () => {
      try {
        localStorage.setItem(seenKey, latest);
      } catch {
        /* nothing to do: the banner shows again next time */
      }
    };
    if (!seen) {
      // First visit: everything is new, which is not news.
      remember();
      return;
    }
    const added = orderedMedia.filter((m) => m.takenAt > seen!);
    remember();
    if (added.length === 0) return;
    setFresh({ count: added.length, day: photoDay(added[0]!) });
    setFreshOpen(true);
  }, [orderedMedia, slug]);

  // Photo markers as in the app: nested groups per half zoom step that glide apart and together as the zoom
  // passes a step (lib/photoGroups, the same layer as the trip page's map). A group zooms in until it splits; a
  // single photo opens the viewer.
  const photoLayerRef = useRef<PhotoLayer | null>(null);
  const openPhotoRef = useRef<(id: string) => void>(() => undefined);
  openPhotoRef.current = (id: string) => {
    setLightboxComments(false);
    setLightboxReactions(false);
    setLightboxIndex(indexOf.get(id) ?? 0);
  };
  useEffect(() => {
    const map = mapRef.current;
    if (!map) return;
    const layer = new PhotoLayer(map, {
      thumbUrl: thumb,
      colorOf: (userId) => lineColorRef.current(userId),
      onOpen: (group) => {
        const front = group.front;
        if (group.members.length > 1) {
          map.easeTo({ center: [front.longitude, front.latitude], zoom: Math.min(map.getZoom() + 2.5, 16) });
          return;
        }
        openPhotoRef.current(front.id);
      },
    });
    photoLayerRef.current = layer;
    const onZoom = (e: { originalEvent?: unknown }) => layer.regroup(Boolean(e.originalEvent));
    map.on('zoomend', onZoom);
    return () => {
      map.off('zoomend', onZoom);
      layer.destroy();
      photoLayerRef.current = null;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mapReady, thumb]);

  // The trip (and so its colour) can come in after the photos are on the map.
  useEffect(() => {
    photoLayerRef.current?.recolor();
  }, [lineColor]);

  // Once the map has loaded. Waiting for its 'load' event when isStyleLoaded() said no never put a photo on the
  // map at all: that answer is also no while tiles are still coming in, long after 'load' has gone by.
  useEffect(() => {
    const layer = photoLayerRef.current;
    if (!mapReady || !layer) return;
    layer.setPhotos(orderedMedia as MediaItem[], false);
  }, [orderedMedia, mapReady, thumb]);

  // One section per day, exactly like the app's timeline: the date, the places
  // that day touched (day trips included), the weather, then the photos. The
  // numbered stop bullets that used to sit in between are gone — they repeated
  // information the day rows already carry, and they put a day trip's photos
  // under the city you slept in.
  const entries = useMemo<DayEntry[]>(() => {
    const days = new Map<string, SharedMedia[]>();
    for (const item of orderedMedia) {
      const day = photoDay(item);
      days.set(day, [...(days.get(day) ?? []), item]);
    }
    // A day with only a story and no photos still gets its section, as in the app.
    for (const note of notes) {
      if (!days.has(note.day)) days.set(note.day, []);
    }

    // Every place that day covers, in itinerary order. A day trip is stored
    // with zero nights (arrival === departure), so it has to be matched on its
    // arrival day as well.
    const placeFor = (date: string) => {
      const onDay = stops.filter((s) => {
        if (LEG_NAMES.has(s.name)) return false;
        const from = s.arrivalDate.slice(0, 10);
        const to = s.departureDate.slice(0, 10);
        return date === from || (date > from && date < to);
      });
      const located = onDay.filter((s) => s.latitude !== null && s.longitude !== null);
      const last = located[located.length - 1];
      return {
        place: onDay.length > 0 ? onDay.map((s) => s.name).join(' \u00b7 ') : null,
        flag: last?.countryCode ?? null,
        lat: last?.latitude ?? null,
        lon: last?.longitude ?? null,
      };
    };

    return [...days.entries()]
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([date, items]) => ({ date, items, ...placeFor(date) }));
  }, [stops, orderedMedia, notes]);

  const notesByDay = useMemo(() => {
    const map = new Map<string, TripNote[]>();
    for (const note of notes) map.set(note.day, [...(map.get(note.day) ?? []), note]);
    return map;
  }, [notes]);

  const placeByDay = useMemo(() => {
    const map = new Map<string, string>();
    for (const entry of entries) if (entry.place) map.set(entry.date, entry.place);
    return map;
  }, [entries]);

  // The page wears its cover, as the trip page in the app: the figures, the map's ground and its button.
  const coverId = trip?.resolvedCoverId ?? null;
  const coverSrc = coverId ? thumb(coverId, 'preview') : null;
  const { tone: coverTone, settled: toneSettled } = useCoverToneState(coverId, coverId ? thumb(coverId) : undefined);
  const toned = coverVars(coverTone, trip?.color);
  const groundTone = toneOf(coverTone, trip?.color);
  useEffect(() => {
    const map = mapRef.current;
    if (!map || !mapReady) return;
    tintGround(map, getMapStyleId() === 'satellite' ? null : groundTone, resolvedTheme() === 'dark');
  }, [mapReady, groundTone]);

  // Shown when all of it is there: the trip, its cover drawn, its colour known and the map standing on it. Never
  // longer than a moment after the trip came in, or a few seconds at all.
  const ready =
    loaded && (routeIn || routeWaited) && (!coverSrc || coverDone === coverSrc) && toneSettled && mapSettled;
  useEffect(() => {
    if (!loaded) return;
    const timer = window.setTimeout(() => setRouteWaited(true), ROUTE_GRACE_MS);
    return () => window.clearTimeout(timer);
  }, [loaded]);
  // Shown and fading in, in one go: a frame in between would flash the page at full strength first.
  // Once: a later timer must not fade it in a second time.
  const revealOnce = useRef(false);
  const reveal = useCallback(() => {
    if (revealOnce.current) return;
    revealOnce.current = true;
    setRevealed(true);
    setRevealing(true);
  }, []);
  useEffect(() => {
    if (ready) reveal();
  }, [ready, reveal]);
  useEffect(() => {
    if (!loaded) return;
    const timer = window.setTimeout(reveal, SETTLE_CAP_MS);
    return () => window.clearTimeout(timer);
  }, [loaded, reveal]);
  useEffect(() => {
    const timer = window.setTimeout(reveal, OPEN_CAP_MS);
    return () => window.clearTimeout(timer);
  }, [reveal]);
  useEffect(() => {
    if (!revealed) return;
    const timer = window.setTimeout(() => setRevealing(false), 600);
    return () => window.clearTimeout(timer);
  }, [revealed]);

  const isOn = trip ? tripIsOn(trip.startDate, trip.endDate) : false;
  /** Where they are today: today's day trip, else the place they sleep, else the last place they reached. */
  const nowPlace = useMemo<NowPlace | null>(() => {
    if (!isOn) return null;
    const d = new Date();
    const day = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    const located = stops.filter((s) => !LEG_NAMES.has(s.name) && s.latitude !== null && s.longitude !== null);
    const from = (s: SharedStop) => s.arrivalDate.slice(0, 10);
    const dayTrip = located.find((s) => s.parentStopId && (s.dayTripDate ?? from(s)) === day);
    const staying = located.find((s) => !s.parentStopId && from(s) <= day && day < s.departureDate.slice(0, 10));
    const reached = located.filter((s) => !s.parentStopId && from(s) <= day).pop();
    const at = dayTrip ?? staying ?? reached;
    return at ? { name: at.name, flag: at.countryCode, lat: at.latitude, lon: at.longitude } : null;
  }, [isOn, stops]);
  // Only when there is something new for you (Mark): on a first visit while the trip is on, else photos since the last one.
  const showNewest = seenBefore === null ? isOn : newSince(orderedMedia, seenBefore);

  return (
    <div
      className={`share-view ${toned ? 'cover-toned' : ''} ${revealed ? '' : 'waiting'} ${revealing ? 'revealing' : ''}`}
      style={toned}
    >
      <ShareTopbar onOpen={() => setInvite(true)} />

      {/* The same top as the trip page in the app: the cover card, and the figures in its tone under it. */}
      <SharedCover
        shareKey={slug}
        title={trip?.title ?? '\u00a0'}
        dates={trip ? formatDates(trip.startDate, trip.endDate) : null}
        coverSrc={coverSrc}
        onCoverReady={setCoverDone}
        tone={toneOf(coverTone, trip?.color)}
        facts={
          !trip
            ? null
            : resolveFacts(
                {
                  distanceKm: trip.stats.distanceKm,
                  days: trip.stats.days,
                  stops: trip.stats.stops,
                  photoCount: trip.stats.photoCount,
                  travellers: countTravellers(trip.members),
                  countries: trip.stats.countries.length,
                },
                null,
              )
        }
      />


      {trip?.description && <p className="share-description">{trip.description}</p>}

      <div className="share-map">
        <div ref={mapContainerRef} className="share-map-inner" />
        {/* Back to the whole trip. Panning and pinching a map is how you get
            lost on one, and a map you cannot get back from is a map you stop
            touching. */}
        {mapReady && (
          <button
            type="button"
            className="share-map-recenter"
            aria-label={t('share.page.recenter')}
            title={t('share.page.recenter')}
            onClick={() => {
              const bounds = homeBoundsRef.current;
              if (bounds && mapRef.current) {
                mapRef.current.fitBounds(bounds, { padding: 70, maxZoom: 12, duration: 700 });
              }
            }}
          >
            <Icon name="frame" size={19} />
          </button>
        )}
      </div>

      {/* Where they are now and straight to the newest photos, both under the map (Mark); side by side when the
          page is wide. */}
      {((trip && nowPlace) || (showNewest && entries.length > 0)) && (
        <div className="share-now-row">
          {trip && nowPlace && (
            <ShareNow
              startDate={trip.startDate}
              endDate={trip.endDate}
              place={nowPlace}
              onOpen={entries.length > 0 ? () => jumpToDay(entries[entries.length - 1]!.date) : undefined}
            />
          )}
          {showNewest && entries.length > 0 && (
            <NewestButton
              photos={orderedMedia}
              renderFace={(id) => <img src={thumb(id)} alt="" loading="lazy" decoding="async" />}
              onGo={(day) => jumpToDay(day)}
            />
          )}
        </div>
      )}

      {entries.length > 0 && (
        <section className="share-section">
          {/* Same markup and classes as the app's timeline, so the shared page
              reads identically: one row per day with its places and weather. */}
          {/* Straight to a city, the same row of pills the app's timeline has. */}
          <StopJump
            stops={stops}
            days={entries.map((entry) => entry.date)}
            media={orderedMedia}
            renderThumb={(id, onMissing) => (
              <img
                src={thumb(id)}
                alt=""
                loading="lazy"
                decoding="async"
                onError={onMissing}
              />
            )}
          />
          <div className="timeline">
            {entries.map((entry) => (
              // The day and its place are written onto the section so the
              // fast-scroll grip can say where the page is.
              <section
                key={entry.date}
                className="timeline-day"
                data-day={entry.date}
                data-place={entry.place ?? undefined}
              >
                <h3>
                  <span className="timeline-dot" />
                  <span className="timeline-day-label">
                    <span className="timeline-day-top">
                      {formatPhotoDay(entry.date)}
                    </span>
                    {(entry.place || entry.lat !== null) && (
                      <span className="timeline-day-meta">
                        {entry.place && (
                          <span className="timeline-place">
                            <Flag code={entry.flag} size={15} /> {entry.place}
                          </span>
                        )}
                        {entry.lat !== null && entry.lon !== null && (
                          <WeatherBadge lat={entry.lat} lon={entry.lon} day={entry.date} />
                        )}
                      </span>
                    )}
                  </span>
                </h3>
                {/* The day's story, to read: no comments under it on a share link (Mark); the photos keep theirs. */}
                {notesByDay.has(entry.date) && (
                  <DayNote day={entry.date} notes={notesByDay.get(entry.date)!} canEdit={false} />
                )}
                {/* Justified rows, same as the app: each photo keeps its own
                    shape instead of being cropped into a square. */}
                <PhotoGrid items={entry.items} className="timeline-grid">
                  {(item) => (
                    <figure
                      className="timeline-photo"
                      // Named so a jump from the places rail can land on this
                      // photo rather than on the top of the day it is in.
                      data-media-id={item.id}
                      role="button"
                      onClick={() => openPhoto(item.id)}
                    >
                      <img
                        src={thumb(item.id, gridSize)}
                        alt=""
                        className="timeline-img"
                        loading="lazy"
                        decoding="async"
                        // The shapes are already known, so the browser can size
                        // and decode without waiting for the header bytes.
                        width={item.width ?? undefined}
                        height={item.height ?? undefined}
                        onLoad={(e) => e.currentTarget.setAttribute('data-loaded', '1')}
                        // A cached image is already complete by the time React
                        // attaches onLoad, and would otherwise stay invisible.
                        ref={(el) => {
                          if (el?.complete) el.setAttribute('data-loaded', '1');
                        }}
                      />
                      {item.assetType === 'VIDEO' && (
                        <span className="timeline-video">
                          <Icon name="play" size={22} />
                        </span>
                      )}
                      {/* Top right, side by side: liked, and talked about. */}
                      <span className="photo-flags">
                        <StoryFlag caption={item.caption} />
                        <ReactionBadge summary={reactions.summary(item.id)} onOpen={() => openPhoto(item.id, false, true)} />
                        <CommentFlag
                          count={grouped.byMedia.get(item.id)?.length ?? 0}
                          onOpen={() => openPhoto(item.id, true)}
                        />
                      </span>
                    </figure>
                  )}
                </PhotoGrid>
              </section>
            ))}
          </div>
        </section>
      )}

      <footer className="share-footer">
        {tr('share.page.sharedWith', {
          brand: () => (
            <>
              <LogoMark size={18} /> <strong>MarkMySteps</strong>
            </>
          ),
        })}
      </footer>

      {/* The same grip the app has: a trip of three months is a very long page
          to flick through, and this one scrolls the document itself. */}
      <FastScroll />

      {/* Once, on a phone: the app in one tap (Mark). */}
      <AppInvite slug={slug} owner={trip?.members.find((m) => m.role === 'OWNER')?.user.displayName || null} open={invite} onOpenChange={setInvite} />

      {/* Straight back to the top, in the corner as in the apps. */}
      {!atTop && (
        <button
          type="button"
          className={`share-backtop ${freshShown && fresh ? 'above-fresh' : ''}`}
          aria-label={t('trip.backToTop')}
          onClick={scrollPageToTop}
        >
          <Icon name="chevron-up" size={20} />
        </button>
      )}

      {/* What you came back for. */}
      {freshShown && fresh && (
        <div className={`share-fresh ${freshClosing ? 'closing' : ''}`} role="status">
          <span className="share-fresh-text">
            {t('share.page.fresh', { count: fresh.count })}
          </span>
          <button
            type="button"
            className="share-fresh-go"
            onClick={() => {
              jumpToDay(fresh.day);
              setFreshOpen(false);
            }}
          >
            {t('share.page.view')}
          </button>
          <button
            type="button"
            className="share-fresh-close"
            aria-label={t('common.close')}
            onClick={() => setFreshOpen(false)}
          >
            <Icon name="close" size={16} />
          </button>
        </div>
      )}

      {/* The app's viewer, not a second one that merely looked like it: the
          same pinch, double-tap and drag zoom, the same paging and the same
          swipe to dismiss. It only gets told where the pixels live. */}
      {lightboxIndex !== null && lightboxItems[lightboxIndex] && (
        <Lightbox
          items={lightboxItems}
          index={lightboxIndex}
          srcFor={(item, size) => thumb(item.id, size)}
          videoSrcFor={(item) => videoSrc(item.id)}
          onNavigate={setLightboxIndex}
          onClose={() => setLightboxIndex(null)}
          comments={commentsAdapter}
          startWithComments={lightboxComments}
          startWithReactions={lightboxReactions}
          reactions={reactions}
          // The day's own places, for a photo whose coordinate the map cannot
          // put a name to.
          placeFallbackFor={(item) => placeByDay.get(photoDay(item)) ?? null}
        />
      )}
    </div>
  );
}

/** How far down the page we are, whichever box the browser is scrolling. */
function scrollTopOf(): number {
  return Math.max(document.body.scrollTop, document.scrollingElement?.scrollTop ?? 0);
}

/** And back to the start of it. */
function scrollPageToTop(): void {
  window.dispatchEvent(new Event('mms:fastscroll-hide'));
  document.body.scrollTo({ top: 0, behavior: 'smooth' });
  document.scrollingElement?.scrollTo({ top: 0, behavior: 'smooth' });
}

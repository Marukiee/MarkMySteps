import { Style, StatusBar } from '@capacitor/status-bar';
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import type {
  CSSProperties,
  MouseEvent as ReactMouseEvent,
  TouchEvent as ReactTouchEvent,
  WheelEvent as ReactWheelEvent,
} from 'react';
import { createPortal } from 'react-dom';
import { api, getServerBase } from '../api/client';
import type { MediaItem } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { formatPhotoDay } from '../lib/colors';
import { photoDay } from '../lib/photoDay';
import { deviceMediaUri, isDeviceMediaId } from '../lib/deviceMedia';
import { mediaSrc } from '../lib/gallery';
import { isLocalMode } from '../lib/localMode';
import { isNativeApp } from '../lib/native';
import { nativeViewerAvailable } from '../lib/nativeViewer';
import { ZOOM } from '../lib/sharpMath';
import { cachedImage, decoded, loadImage, preloadImage, retainImage } from './AuthImage';
import { Icon } from './Icon';
import { deepestBefore, SharpPiece } from './SharpPiece';
import { FetchRing } from './FetchRing';
import { NativeLightbox } from './NativeLightbox';
import { ViewerStrip } from './ViewerStrip';
import { PhotoCommentsAdapter, PhotoCommentsPanel } from './PhotoComments';
import { useExit } from '../lib/useExit';
import { useMedia } from '../lib/useMedia';
import { ReactionBar, ReactionsAdapter } from './PhotoReactions';
import { StoryPanel, StoryText, type StoryAdapter } from './PhotoStory';
import { usePlaceName, useViewerTools } from './viewerTools';
import { t } from '../i18n';
import './lightbox.css';

/** How the photo is currently framed: a scale plus a translation in CSS pixels. */
interface View {
  scale: number;
  x: number;
  y: number;
}

const FIT: View = { scale: 1, x: 0, y: 0 };
/** Where one double-tap lands. Enough to read a sign, not so far you are lost. */
const ZOOM_TAP = 2.5;
/** Within this long after a tap a second one makes it a double tap, in ms; only after it do the buttons answer the first. */
const TAP_WAIT = 300;
/** Let go of below this, a photo goes back to its normal size. */
const NEARLY_FIT = 1.15;

/**
 * On a phone, and on any other touch screen, the photo fills the screen and moves as it does in the app
 * (PhotoViewer.kt): the next one slides in beside it, and pulled down it follows the thumb. With a mouse there is
 * nothing to swipe, so a computer keeps the arrows and the frame around the photo.
 */
const FULL = '(max-width: 720px), (pointer: coarse)';
/** The app's own measures: how far down it is all the way small, where letting go closes it, and how small that is. */
const PULL_RANGE = 0.35;
const PULL_CLOSE = 0.15;
const PULL_SCALE = 0.6;
/** Let go faster than this (in pixels a millisecond) counts as a flick. */
const FLICK = 0.4;
/** The corners of a photo while it is pulled, as on its tile. */
const PULL_ROUND = 16;

export interface LightboxProps {
  items: MediaItem[];
  index: number;
  onClose: () => void;
  onNavigate: (index: number) => void;
  /** When set (trip owner), shows the "set as cover" action. */
  coverTripId?: string;
  onCoverSet?: () => void;
  /**
   * The stop this photo was taken at, when the viewer may make it that stop's
   * face in the timeline rail. Owner-only, like the trip cover: it is the
   * picture the people at home come to know the place by.
   */
  stopCoverFor?: (item: MediaItem) => { id: string; name: string } | null;
  onSetStopCover?: (stopId: string, mediaId: string) => Promise<void>;
  /**
   * What the trip itself says this photo's place is called, for when the
   * geocoder has nothing.
   *
   * A photo given its position by MarkMySteps rather than by the camera sits
   * wherever the tracked route was that minute — a motorway, a field, the
   * middle of a fjord — and asking a map what that spot is called often gets
   * no answer at all. The trip knows: it is the stop whose days that photo
   * falls in.
   */
  placeFallbackFor?: (item: MediaItem) => string | null;
  /**
   * Where the pixels come from, for viewers that are not the signed-in app.
   *
   * The public share page reaches its photos through a link token rather than
   * a bearer header, so it hands in its own URL builder and the viewer skips
   * the authorized fetch, the Immich deep link and the cover action. Everything
   * else — zoom, pinch, double-tap, paging, the swipe to dismiss — is the same
   * code, because it should be the same viewer.
   */
  srcFor?: (item: MediaItem, size: 'thumbnail' | 'preview' | 'original') => string;
  /** Playback URL for a video, for those same viewers. */
  videoSrcFor?: (item: MediaItem) => string;
  /** Comments under each photo, when this viewer shows them. */
  comments?: PhotoCommentsAdapter;
  /** Open on the comments rather than on the bare photo (the grid's flag). */
  startWithComments?: boolean;
  /** Open with the likes in view, who liked it: a tap on the likes of a photo. */
  startWithReactions?: boolean;
  /** Emoji on each photo, when this viewer shows them. */
  reactions?: ReactionsAdapter;
  /** Writing the story with a photo (the pencil), for whoever may: left out on the share page and on followed trips. */
  stories?: StoryAdapter;
}

/**
 * The history step a closing lightbox still owes, for one tick. See the
 * back-gesture effect in Lightbox.
 */
let pendingBack: number | null = null;

/**
 * The photo viewer. On the iPhone it is drawn natively (NativeLightbox), with
 * the system's own zoom, video player and Liquid Glass bars; everywhere else,
 * and on the share page, which reaches its photos through a link rather than
 * a session, it is the one below.
 */
export function Lightbox(props: LightboxProps) {
  if (!props.srcFor && nativeViewerAvailable()) return <NativeLightbox {...props} />;
  return <WebLightbox {...props} />;
}

function WebLightbox({
  items,
  index,
  onClose,
  onNavigate,
  coverTripId,
  onCoverSet,
  stopCoverFor,
  onSetStopCover,
  placeFallbackFor,
  srcFor,
  videoSrcFor,
  comments,
  startWithComments = false,
  startWithReactions = false,
  reactions,
  stories,
}: LightboxProps) {
  const { user } = useAuth();
  // Three states, not two: a menu that is only ever mounted or not cannot
  // animate itself away — it was simply gone the moment you tapped past it.
  const [menu, setMenu] = useState<'closed' | 'open' | 'closing'>('closed');
  const menuOpen = menu === 'open';
  const closeMenu = () => setMenu((m) => (m === 'open' ? 'closing' : m));
  const [videoUrl, setVideoUrl] = useState<string | null>(null);
  const touchRef = useRef<{ x: number; y: number } | null>(null);
  const [closing, setClosing] = useState(false);
  // Stays open while paging: reading what people said about a run of photos
  // should not take a tap per photo to bring back.
  const [commentsOpen, setCommentsOpen] = useState(startWithComments);
  // The comments slide back down before they unmount, as they came up.
  const [commentsShown, commentsClosing] = useExit(commentsOpen, 220);
  const [reactionsOpen, setReactionsOpen] = useState(startWithReactions);
  // The panel to write the story: it slides back down before it unmounts, as the comments do.
  const [storyOpen, setStoryOpen] = useState(false);
  const [storyShown, storyClosing] = useExit(storyOpen, 220);
  /** The buttons over the photo: a tap on the photo shows or hides them at once. */
  const [chrome, setChrome] = useState(true);
  /** How far a finger has dragged the photo sideways, for the strip to follow. */
  const [swipeDx, setSwipeDx] = useState(0);
  /**
   * After a swipe has paged: the next photo comes in from the side it was
   * swiped from, a short way, rather than the dragged frame sliding back.
   */
  const [enterFrom, setEnterFrom] = useState<number | null>(null);
  // Measured there first, so it glides from that spot, and in the same frame: waiting for one would be a hitch.
  useLayoutEffect(() => {
    if (enterFrom === null) return;
    wrapRef.current?.getBoundingClientRect();
    setEnterFrom(null);
  }, [enterFrom]);
  /** The photo fills the screen, as in the app. */
  const full = useMedia(FULL);
  /** How far it is pulled away from its place, down to close it. */
  const [pull, setPull] = useState<{ x: number; y: number } | null>(null);
  // Read by the back gesture below, which is registered once per session.
  const layersRef = useRef({ comments: false, reactions: false, story: false });
  layersRef.current = { comments: commentsOpen, reactions: reactionsOpen, story: storyOpen };
  // The reaction choices close on the press itself (a popover's own listener), so by the time that press becomes a
  // click nothing looks open any more. When the choices closed, and when the latest press began: a click of the
  // press that closed them only closes them, never the viewer as well.
  const choicesClosedAt = useRef(-1);
  const pressedAt = useRef(0);
  const pressClosedChoices = () => choicesClosedAt.current >= pressedAt.current;
  const changeReactions = useCallback((open: boolean) => {
    if (!open) choicesClosedAt.current = performance.now();
    setReactionsOpen(open);
  }, []);

  // ---- Zoom ------------------------------------------------------------
  const wrapRef = useRef<HTMLDivElement>(null);
  const [view, setView] = useState<View>(FIT);
  /** How deep the file of this photo goes, once it is in (see SharpPiece); until then by the size the server gave. */
  const zoomMax = useRef<number | null>(null);
  /** How much of that file is in while it is on its way; undefined when none is. */
  const [fetching, setFetching] = useState<number | null | undefined>(undefined);
  const clampScale = (s: number) => {
    const most =
      item?.assetType === 'VIDEO'
        ? ZOOM
        : (zoomMax.current ?? (item ? deepestBefore(item, (photoEl()?.offsetWidth ?? 0) * (window.devicePixelRatio || 1)) : ZOOM));
    // Deeper than the photo turns out to go is never taken back, it only goes no further.
    return Math.min(Math.max(most, view.scale), Math.max(1, s));
  };
  // Off while a finger is down (the photo must track the finger exactly), on
  // for the jumps a double-tap or a released pinch make.
  const [eased, setEased] = useState(false);
  const gesture = useRef({
    mode: 'none' as 'none' | 'swipe' | 'pan' | 'pinch' | 'holdzoom',
    sx: 0,
    sy: 0,
    start: FIT,
    dist: 1,
    // Focal point of the gesture, and the centre of the photo as it would sit
    // unzoomed. Both measured once at touchdown: nothing reflows mid-gesture,
    // and reading the element's box back while it is being transformed gives
    // the box you just moved.
    fx: 0,
    fy: 0,
    cx: 0,
    cy: 0,
    moved: false,
    at: 0,
    // Full screen: which way this drag goes once that is clear, where the finger was then, how far the photos were
    // still away from their place when it landed, and its last moments, for how fast it was let go.
    way: null as null | 'page' | 'pull',
    ox: 0,
    oy: 0,
    base: 0,
    /** The menu was open when the finger landed: that touch only closes it. */
    menu: false,
    trail: [] as { at: number; x: number; y: number }[],
  });
  const tap = useRef({ at: 0, x: 0, y: 0 });
  /** The buttons come or go once it is sure that a tap is not the first of two: a double tap only zooms, they stay as they are. */
  const barsTimer = useRef<number | undefined>(undefined);
  const keepBars = () => {
    const waiting = barsTimer.current !== undefined;
    window.clearTimeout(barsTimer.current);
    barsTimer.current = undefined;
    return waiting;
  };
  const flipBarsSoon = () => {
    keepBars();
    barsTimer.current = window.setTimeout(() => {
      barsTimer.current = undefined;
      // From here on a next tap is a new one.
      tap.current = { at: 0, x: 0, y: 0 };
      setChrome((c) => !c);
    }, TAP_WAIT);
  };
  useEffect(() => () => window.clearTimeout(barsTimer.current), []);
  /**
   * When a finger last did something.
   *
   * A touchscreen also sends the mouse events it thinks a mouse would have
   * sent, so the double-tap that had just zoomed in was followed by a
   * synthetic dblclick that zoomed straight back out.
   */
  const lastTouch = useRef(0);

  const photoEl = () => wrapRef.current?.querySelector('.lightbox-page.current .lightbox-img') as HTMLElement | null;
  /** The room there is for the photo, full screen. */
  const room = () => {
    const el = wrapRef.current?.parentElement;
    return { w: el?.clientWidth || window.innerWidth, h: el?.clientHeight || window.innerHeight };
  };

  /** Where the photo's centre sits when the given view is applied to it. */
  const originOf = (v: View) => {
    // Full screen it lies in the middle, also while it is still gliding there.
    if (full) return { x: room().w / 2, y: room().h / 2 };
    const el = photoEl();
    if (!el) return { x: 0, y: 0 };
    const r = el.getBoundingClientRect();
    return { x: r.left + r.width / 2 - v.x, y: r.top + r.height / 2 - v.y };
  };

  /** Keep the photo's edges out of the empty space around it. */
  const clamp = (v: View): View => {
    const el = photoEl();
    const scale = clampScale(v.scale);
    const w = el?.offsetWidth ?? 0;
    const h = el?.offsetHeight ?? 0;
    const most = full ? room() : { w, h };
    const mx = Math.max(0, w * scale - most.w) / 2;
    const my = Math.max(0, h * scale - most.h) / 2;
    return {
      scale,
      x: Math.min(mx, Math.max(-mx, v.x)),
      y: Math.min(my, Math.max(-my, v.y)),
    };
  };

  /**
   * Scale to `scale` while the point under (fx, fy) stays under (fx, fy).
   *
   * A point p on screen is `q * scale + translate` for some point q on the
   * photo; solving for the translate that leaves p where it is gives the line
   * below. Without it, zooming always pulls towards the middle of the photo and
   * whatever you were actually looking at slides off screen.
   */
  const zoomAround = (scale: number, fx: number, fy: number, from: View, origin: { x: number; y: number }) => {
    const px = fx - origin.x;
    const py = fy - origin.y;
    const k = clampScale(scale) / from.scale;
    return clamp({ scale, x: px - (px - from.x) * k, y: py - (py - from.y) * k });
  };

  /** Let go of at nearly its normal size it goes all the way back: hardly zoomed in, a swipe would move it and not page. */
  const settle = (v: View) => {
    if (v.scale <= NEARLY_FIT) {
      setEased(true);
      setView(FIT);
    } else {
      setView(clamp(v));
    }
  };

  const zoomed = view.scale > 1.02;

  // A new photo arrives fitted; the zoom you left on the previous one is not
  // an opinion about this one.
  useEffect(() => {
    setEased(false);
    setView(FIT);
    zoomMax.current = null;
    setFetching(undefined);
    closeMenu();
    // A half-written story stays with its photo, not on the next one.
    setStoryOpen(false);
    gesture.current.mode = 'none';
  }, [index]);

  // Off the screen once its exit has played.
  useEffect(() => {
    if (menu !== 'closing') return;
    const timer = window.setTimeout(() => setMenu('closed'), 150);
    return () => window.clearTimeout(timer);
  }, [menu]);

  // Animate out before unmounting; closing used to be an abrupt cut.
  // Closing glides out calmly, in one movement (see .lightbox.closing).
  const close = () => {
    setClosing(true);
    window.setTimeout(onClose, 300);
  };
  const item = items[index];
  const place = usePlaceName(item, placeFallbackFor);
  const { actionsFor, note } = useViewerTools({
    item,
    userId: user?.id,
    coverTripId,
    onCoverSet,
    stopCoverFor,
    onSetStopCover,
    srcFor,
  });

  // Fetch a short-lived playback URL when a video is shown.
  useEffect(() => {
    setVideoUrl(null);
    if (item?.assetType !== 'VIDEO') return;
    // A share link has no bearer token to trade for a playback URL; its own
    // proxy is already reachable with the link token it was handed.
    if (videoSrcFor) {
      setVideoUrl(videoSrcFor(item));
      return;
    }
    // A video that never left the phone plays from the phone; there is no
    // playback URL to ask the server for, and asking would only 404.
    if (isDeviceMediaId(item.id)) {
      setVideoUrl(mediaSrc(deviceMediaUri(item.id)));
      return;
    }
    let cancelled = false;
    api<{ url: string }>(`/media/${item.id}/video-url`)
      .then((res) => {
        if (!cancelled) setVideoUrl(`${getServerBase()}${res.url}`);
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [item?.id, item?.assetType]);

  // The lightbox is a dark overlay — flip the native status bar to light icons
  // so the clock/battery stay legible, then restore on close.
  useEffect(() => {
    if (!isNativeApp()) return;
    void StatusBar.setStyle({ style: Style.Dark });
    return () =>
      void StatusBar.setStyle({
        style: document.documentElement.dataset.theme === 'dark' ? Style.Dark : Style.Light,
      });
  }, []);

  // A back gesture should close the photo, not walk out of the trip.
  useEffect(() => {
    // Mounted again within the same tick (React's development double-mount):
    // the entry the last mount pushed is still there, so it is kept rather than
    // stepped back over and pushed anew. That step and that push used to race,
    // the step won, and every photo shut itself a moment after it opened.
    if (pendingBack !== null) {
      window.clearTimeout(pendingBack);
      pendingBack = null;
    } else {
      window.history.pushState({ mmsLightbox: true }, '');
    }
    let popped = false;
    const onPop = () => {
      // A layer on top of the photo closes first, and the photo keeps its
      // own history entry for the next back.
      if (layersRef.current.reactions || layersRef.current.comments || layersRef.current.story) {
        setReactionsOpen(false);
        setCommentsOpen(false);
        setStoryOpen(false);
        window.history.pushState({ mmsLightbox: true }, '');
        return;
      }
      popped = true;
      // Down and out with its animation, the same as the ✕ and the swipe. A
      // back gesture used to take the photo off the screen in one frame.
      close();
    };
    window.addEventListener('popstate', onPop);
    return () => {
      window.removeEventListener('popstate', onPop);
      if (popped) return;
      pendingBack = window.setTimeout(() => {
        pendingBack = null;
        window.history.back();
      }, 0);
    };
    // Mounted once per lightbox session; navigating between photos must not
    // push another entry.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Fetch the neighbours ahead of time, so paging lands on a photo instead of
  // on a placeholder. One either way: any more and a fast scroll through an
  // album is pulling down photos nobody stopped on.
  useEffect(() => {
    for (const i of [index + 1, index - 1]) {
      const next = items[i];
      if (!next || next.assetType === 'VIDEO') continue;
      if (srcFor) new Image().src = srcFor(next, 'preview');
      else if (!isDeviceMediaId(next.id)) preloadImage(`/media/${next.id}/thumbnail`);
    }
  }, [index, items, srcFor]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      // Typing a comment: the arrows move the cursor, not the album.
      const target = e.target as HTMLElement | null;
      if (target?.closest?.('input, textarea')) {
        if (e.key === 'Escape') {
          if (storyOpen) setStoryOpen(false);
          else setCommentsOpen(false);
        }
        return;
      }
      if (e.key === 'Escape') {
        if (storyOpen) setStoryOpen(false);
        else if (reactionsOpen) setReactionsOpen(false);
        else if (commentsOpen) setCommentsOpen(false);
        else close();
        return;
      }
      if (e.key === 'ArrowLeft' && index > 0) onNavigate(index - 1);
      if (e.key === 'ArrowRight' && index < items.length - 1) onNavigate(index + 1);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [index, items.length, onClose, onNavigate, commentsOpen, reactionsOpen, storyOpen]);

  // The strip stays where it is when the reaction choices open: they lie over it. Lifting it out of their way
  // pushed it over the photo, and when the measuring missed it did not move at all (Mark).

  if (!item) return null;
  const onDevice = isDeviceMediaId(item.id);
  const actions = actionsFor(item);
  const commentCount = comments?.list({ mediaId: item.id }).length ?? 0;
  const story = item.caption?.trim() ? item.caption : null;
  // The pencil: only on a photo that is on the server, from a server that knows stories, for who may write them.
  const canWriteStory = !!stories && !onDevice && item.caption !== undefined;

  /**
   * One handler for everything a finger can mean on a photo.
   *
   * Fitted: a drag pages through the album or throws the photo away, exactly as
   * before. Zoomed in, that same drag moves the photo instead, because there is
   * now something to move. On top of that: pinch, double-tap to jump to 2.5x
   * and back, and double-tap-and-hold, where dragging up zooms in and down
   * zooms out without ever lifting your thumb.
   */
  const onTouchStart = (e: ReactTouchEvent) => {
    lastTouch.current = Date.now();
    // The arrows sit inside the photo's own gesture area, so a quick double tap
    // on "next" was reaching the double-tap-to-zoom. Paging fast is the whole
    // point of the arrows; they are never a gesture on the photo.
    if ((e.target as Element | null)?.closest?.('.lightbox-nav')) return;
    // Gone the moment a finger lands, rather than when it lifts: a pinch or a
    // drag never becomes a click, so it would otherwise stay open underneath.
    closeMenu();
    setEased(false);
    const g = gesture.current;
    g.menu = menuOpen;
    const origin = originOf(view);
    // A video has its own scrubber and play button; zooming it would fight
    // them, so it keeps the paging and dismiss swipes and nothing else.
    const video = item.assetType === 'VIDEO';

    if (!video && e.touches.length >= 2) {
      const a = e.touches[0]!;
      const b = e.touches[1]!;
      g.mode = 'pinch';
      g.start = view;
      g.dist = Math.max(1, Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY));
      g.fx = (a.clientX + b.clientX) / 2;
      g.fy = (a.clientY + b.clientY) / 2;
      // The first finger may have started to page: the photo goes back to its place, and this is only zooming.
      g.cx = full ? origin.x : origin.x - swipeDx;
      g.cy = origin.y;
      g.moved = true;
      setSwipeDx(0);
      setPull(null);
      return;
    }

    const t = e.touches[0]!;
    const now = Date.now();
    const second =
      now - tap.current.at < TAP_WAIT &&
      Math.hypot(t.clientX - tap.current.x, t.clientY - tap.current.y) < 44;

    g.mode = video ? 'swipe' : second ? 'holdzoom' : zoomed ? 'pan' : 'swipe';
    g.sx = t.clientX;
    g.sy = t.clientY;
    g.fx = t.clientX;
    g.fy = t.clientY;
    g.cx = origin.x;
    g.cy = origin.y;
    g.start = view;
    g.moved = false;
    g.at = now;
    g.way = null;
    g.trail = [{ at: now, x: t.clientX, y: t.clientY }];
    // Caught while the photos were still gliding: they stay under the finger from where they are.
    g.base = full && wrapRef.current ? new DOMMatrixReadOnly(getComputedStyle(wrapRef.current).transform).m41 : 0;
    if (Math.abs(g.base) > 1) setSwipeDx(g.base);
    else g.base = 0;
    touchRef.current = { x: t.clientX, y: t.clientY };

    // The second tap acts the moment it lands, not when it lifts. Waiting for
    // the lift meant a thumb that rolled a few pixels while pressing was read
    // as the drag-zoom instead, and the photo crept to some scale nobody asked
    // for rather than snapping back to fitted.
    if (second && !video) {
      keepBars();
      setEased(true);
      const next = zoomed ? FIT : zoomAround(ZOOM_TAP, t.clientX, t.clientY, view, origin);
      setView(next);
      // Drag-zoom continues from where the jump landed, so holding on after
      // the second tap still fine-tunes it.
      g.start = next;
      g.cx = origin.x;
      g.cy = origin.y;
      tap.current = { at: 0, x: 0, y: 0 };
    }
  };

  /** Full screen: how far the photos are from their place with the finger this far along. */
  const pagedBy = (dx: number) => {
    const g = gesture.current;
    const by = g.base + dx - g.ox;
    const edge = (by > 0 && index === 0) || (by < 0 && index === items.length - 1);
    return edge ? by * 0.25 : by;
  };

  const onTouchMove = (e: ReactTouchEvent) => {
    const g = gesture.current;
    if (g.mode === 'none') return;

    if (g.mode === 'pinch') {
      if (e.touches.length < 2) return;
      const a = e.touches[0]!;
      const b = e.touches[1]!;
      const dist = Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY);
      setView(
        zoomAround(clampScale((g.start.scale * dist) / g.dist), g.fx, g.fy, g.start, {
          x: g.cx,
          y: g.cy,
        }),
      );
      return;
    }

    const t = e.touches[0]!;
    const dx = t.clientX - g.sx;
    const dy = t.clientY - g.sy;
    // A double-tap-and-hold has to travel further before it counts as a drag:
    // the same 8px that means "you are panning" is well within the wobble of
    // pressing twice in one spot.
    const threshold = g.mode === 'holdzoom' ? 24 : 8;
    if (!g.moved && Math.hypot(dx, dy) > threshold) g.moved = true;

    if (g.mode === 'holdzoom') {
      if (!g.moved) return;
      // 260px of travel doubles or halves it, and it is exponential so the same
      // distance does the same thing whether you are at 1x or at 4x.
      const scale = clampScale(g.start.scale * Math.exp(-dy / 260));
      setView(zoomAround(scale, g.fx, g.fy, g.start, { x: g.cx, y: g.cy }));
      return;
    }

    if (g.mode === 'pan') {
      setView(clamp({ scale: g.start.scale, x: g.start.x + dx, y: g.start.y + dy }));
      return;
    }

    if (full) {
      if (g.mode !== 'swipe' || !g.moved) return;
      g.trail = [...g.trail.filter((p) => Date.now() - p.at < 100), { at: Date.now(), x: t.clientX, y: t.clientY }];
      if (!g.way) {
        // More down than sideways pulls the photo away, sideways pages; from there, so nothing jumps.
        if (dy > 0 && Math.abs(dy) > Math.abs(dx) * 0.8 && g.base === 0) g.way = 'pull';
        else if (Math.abs(dx) > Math.abs(dy)) g.way = 'page';
        g.ox = dx;
        g.oy = dy;
      }
      if (g.way === 'pull') setPull({ x: dx - g.ox, y: dy - g.oy });
      if (g.way === 'page') setSwipeDx(pagedBy(dx));
      return;
    }

    // Paging: the photo, and the strip under it, follow the finger exactly.
    // Past the first or last photo it only gives a little.
    if (g.mode === 'swipe' && g.moved && Math.abs(dx) > Math.abs(dy)) {
      const edge = (dx > 0 && index === 0) || (dx < 0 && index === items.length - 1);
      setSwipeDx(edge ? dx * 0.25 : dx);
    }
  };

  const onTouchEnd = (e: ReactTouchEvent) => {
    lastTouch.current = Date.now();
    const g = gesture.current;
    const t = e.changedTouches[0]!;
    const now = Date.now();

    if (g.mode === 'pinch') {
      // Only once the last finger is up: lifting one of two mid-pinch should
      // not snap the photo back.
      if (e.touches.length === 0) {
        settle(view);
        g.mode = 'none';
      }
      return;
    }

    if (g.mode === 'holdzoom') {
      // The jump itself happened when the finger landed; this only tidies up
      // after whatever dragging followed it.
      settle(view);
      // Consumed, so a third tap starts a fresh pair rather than toggling again.
      tap.current = { at: 0, x: 0, y: 0 };
      g.mode = 'none';
      return;
    }

    if (!g.moved && now - g.at < 320) {
      tap.current = { at: now, x: t.clientX, y: t.clientY };
      // A tap shows or hides the buttons, on a photo once no second tap has
      // followed. With the reactions or the reaction choices open, the tap
      // only closes those, at once; the same for the menu and the panel to write in.
      if (g.menu) g.menu = false;
      else if (storyOpen) setStoryOpen(false);
      else if (commentsOpen) setCommentsOpen(false);
      else if (reactionsOpen) setReactionsOpen(false);
      else if (!pressClosedChoices()) {
        if (item.assetType === 'VIDEO') setChrome((c) => !c);
        else flipBarsSoon();
      }
    }

    if (g.mode === 'pan') {
      settle(view);
      g.mode = 'none';
      return;
    }

    if (full) {
      const dx = t.clientX - g.sx;
      const dy = t.clientY - g.sy;
      const first = g.trail.find((p) => now - p.at < 100);
      const took = Math.max(1, now - (first?.at ?? now));
      const { w, h } = room();
      g.mode = 'none';
      touchRef.current = null;
      setSwipeDx(0);
      if (g.way === 'pull') {
        const away = { x: dx - g.ox, y: dy - g.oy };
        const speed = first ? (t.clientY - first.y) / took : 0;
        if (away.y > h * PULL_CLOSE || (speed > FLICK * 1.5 && away.y > 16)) {
          // On down where it was heading, while everything fades.
          setPull({ x: away.x, y: away.y + h * 0.25 });
          close();
        } else setPull(null);
      } else if (g.way === 'page') {
        const by = pagedBy(dx);
        const speed = first ? (t.clientX - first.x) / took : 0;
        const to = by < 0 && (by < -w * 0.3 || speed < -FLICK) ? index + 1 : by > 0 && (by > w * 0.3 || speed > FLICK) ? index - 1 : index;
        if (to !== index && items[to]) {
          setEnterFrom(by + (to - index) * w);
          onNavigate(to);
        }
      }
      return;
    }

    // Fitted: the old paging and dismiss gestures, untouched.
    const s = touchRef.current;
    g.mode = 'none';
    setSwipeDx(0);
    if (!s) return;
    touchRef.current = null;
    const dx = t.clientX - s.x;
    const dy = t.clientY - s.y;
    if (Math.abs(dx) > 50 && Math.abs(dx) > Math.abs(dy) * 1.5) {
      if (dx > 0 && index > 0) {
        setEnterFrom(-60);
        onNavigate(index - 1);
      } else if (dx < 0 && index < items.length - 1) {
        setEnterFrom(60);
        onNavigate(index + 1);
      }
    } else if (dy > 90 && Math.abs(dy) > Math.abs(dx) * 1.5) {
      close(); // swipe down to dismiss
    }
  };

  /** Mouse: double-click toggles, the wheel zooms, and a drag pans once zoomed. */
  const onDoubleClick = (e: ReactMouseEvent) => {
    if (item.assetType === 'VIDEO') return;
    // The touch handlers have already answered this one.
    if (Date.now() - lastTouch.current < 900) return;
    e.stopPropagation();
    setEased(true);
    setView(zoomed ? FIT : zoomAround(ZOOM_TAP, e.clientX, e.clientY, view, originOf(view)));
  };

  const onWheel = (e: ReactWheelEvent) => {
    if (item.assetType === 'VIDEO') return;
    setEased(false);
    setView(
      zoomAround(clampScale(view.scale * Math.exp(-e.deltaY / 400)), e.clientX, e.clientY, view, originOf(view)),
    );
  };

  const onMouseDown = (e: ReactMouseEvent) => {
    if (!zoomed || e.button !== 0) return;
    e.preventDefault();
    setEased(false);
    const start = view;
    const sx = e.clientX;
    const sy = e.clientY;
    const move = (ev: MouseEvent) =>
      setView(clamp({ scale: start.scale, x: start.x + ev.clientX - sx, y: start.y + ev.clientY - sy }));
    const up = () => {
      window.removeEventListener('mousemove', move);
      window.removeEventListener('mouseup', up);
    };
    window.addEventListener('mousemove', move);
    window.addEventListener('mouseup', up);
  };

  // Portal to <body> so it sits above the fixed tab bar and any page stacking
  // context (the trip detail is itself position:fixed on mobile).
  const pulled = pull ? Math.min(1, Math.max(0, pull.y) / (room().h * PULL_RANGE)) : 0;
  const pullScale = 1 - (1 - PULL_SCALE) * pulled;
  /** The photos there are to see: full screen also the ones beside it, which slide in with a swipe. */
  const pages = full ? [index - 1, index, index + 1].filter((i) => items[i]) : [index];
  return createPortal(
    <div
      style={
        pull
          ? ({
              '--lb-dark': 1 - Math.min(1, pulled * 1.8),
              '--lb-bars': 1 - Math.min(1, pulled * 5),
              '--lb-round': `${PULL_ROUND / pullScale}px`,
            } as CSSProperties)
          : undefined
      }
      className={`lightbox ${full ? 'full' : ''} ${pull ? 'pulled' : ''} ${closing ? 'closing' : ''} ${chrome ? '' : 'chrome-off'} ${
        items.length > 1 ? 'has-strip' : ''
      } ${canWriteStory ? 'has-pencil' : ''} ${story ? 'has-story' : ''} ${storyShown ? 'story-editing' : ''}`}
      // With the menu or a panel open, a tap outside it means "never mind": it
      // closes that, not the photo I was about to act on (Mark: a tap beside
      // the reactions closed the whole viewer).
      onPointerDownCapture={(e) => {
        pressedAt.current = e.timeStamp;
      }}
      onClick={() => {
        if (menuOpen) closeMenu();
        else if (storyOpen) setStoryOpen(false);
        else if (commentsOpen) setCommentsOpen(false);
        else if (reactionsOpen) setReactionsOpen(false);
        else if (!pressClosedChoices()) close();
      }}
      role="dialog"
      aria-modal="true"
    >
      <div className="lightbox-date">
        {formatPhotoDay(photoDay(item))}
        {/* Keyed on the name: the same place keeps the same element and stays
            put, a different one is a new element and fades in. */}
        {(place || full) && (
          <span key={place ?? ''} className="lightbox-place">
            {place}
          </span>
        )}
        {full && (
          <span className="lightbox-at">
            {index + 1} / {items.length}
          </span>
        )}
      </div>
      {/* Dark behind the bars, now that the photo lies under them. */}
      {full && <div className="lightbox-veil top" aria-hidden="true" />}
      {full && !story && <div className="lightbox-veil" aria-hidden="true" />}

      {note && (
        <div className="lightbox-note" role="status">
          {note}
        </div>
      )}

      {/* A photo the server has never seen cannot be its cover, and there is
          nothing in Immich to open — with neither, there is no menu. */}
      {actions.length > 0 && (
        <div className="lightbox-menu" onClick={(e) => e.stopPropagation()}>
          <button
            className="lightbox-menu-btn"
            aria-label={t('common.more')}
            aria-expanded={menuOpen}
            onClick={() => setMenu((m) => (m === 'open' ? 'closing' : 'open'))}
          >
            <Icon name="dots" size={20} />
          </button>
          {menu !== 'closed' && (
            <div
              className={`lightbox-menu-list ${menu === 'closing' ? 'closing' : ''}`}
              role="menu"
            >
              {actions.map((action) => (
                <button
                  key={action.label}
                  role="menuitem"
                  onClick={() => {
                    closeMenu();
                    action.run();
                  }}
                >
                  <Icon name={action.icon} size={16} />
                  {action.label}
                </button>
              ))}
            </div>
          )}
        </div>
      )}

      <button className="lightbox-close" aria-label={t('common.close')} onClick={close}>
        <Icon name="close" size={22} />
      </button>

      <FetchRing part={zoomed && !closing ? fetching : undefined} />

      {/* The stage swallows clicks so tapping the photo does not dismiss the
          viewer, which also kept them from reaching the menu. Touching the
          picture is still "never mind" as far as the menu is concerned. */}
      <figure
        className="lightbox-stage"
        style={pull ? { transform: `translate(${pull.x}px, ${pull.y}px) scale(${pullScale})` } : undefined}
        onClick={(e) => {
          e.stopPropagation();
          if (menuOpen) {
            closeMenu();
            return;
          }
          // A mouse click on the photo shows or hides the buttons, as a tap
          // does (a touch already did that in onTouchEnd). With the reactions
          // open it closes those first, as a click beside the photo does.
          if (Date.now() - lastTouch.current < 700) return;
          if (storyOpen) {
            setStoryOpen(false);
            return;
          }
          if (commentsOpen) {
            setCommentsOpen(false);
            return;
          }
          if (pressClosedChoices()) return;
          if (!(e.target as Element).closest('.lightbox-imgwrap')) return;
          // The second click of two: they only zoom. A slow second one finds the buttons gone already, and puts them back.
          const second = e.detail > 0 && e.detail % 2 === 0;
          if (item.assetType === 'VIDEO' || (second && !keepBars())) setChrome((c) => !c);
          else if (!second) flipBarsSoon();
        }}
      >
        <div
          className={`lightbox-imgwrap ${zoomed ? 'zoomed' : ''} ${
            swipeDx !== 0 || enterFrom !== null ? 'following' : ''
          }`}
          style={{
            transform:
              swipeDx !== 0
                ? `translateX(${swipeDx}px)`
                : enterFrom !== null
                  ? `translateX(${enterFrom}px)`
                  : undefined,
          }}
          ref={wrapRef}
          onTouchStart={onTouchStart}
          onTouchMove={onTouchMove}
          onTouchEnd={onTouchEnd}
          onTouchCancel={onTouchEnd}
          onDoubleClick={onDoubleClick}
          onWheel={onWheel}
          onMouseDown={onMouseDown}
        >
          {/* The zoom lives on a wrapper rather than on the photo itself: the
              photo already runs an arrival animation, and a running animation
              outranks an inline transform, so for a third of a second the two
              would be arguing over the same property. */}
          {pages.map((i) => {
            const shown = items[i]!;
            const here = i === index;
            return (
              // Full screen each photo is its own element, which stays the same one when it slides into place; in the
              // frame it is one element, where the photo stays until the next is ready.
              <div
                key={full ? shown.id : 'one'}
                className={`lightbox-page ${here ? 'current' : ''} ${shown.assetType === 'VIDEO' ? 'film' : ''}`}
                style={full ? { transform: `translateX(${(i - index) * 100}%)` } : undefined}
                aria-hidden={!here || undefined}
              >
                <div
                  className="lightbox-zoom"
                  style={
                    here
                      ? {
                          transform: `translate(${view.x}px, ${view.y}px) scale(${view.scale})`,
                          transition: eased ? 'transform 0.26s cubic-bezier(0.22, 1, 0.36, 1)' : 'none',
                        }
                      : undefined
                  }
                >
                  {here && shown.assetType === 'VIDEO' && videoUrl ? (
                    <video className="lightbox-img" src={videoUrl} controls autoPlay playsInline />
                  ) : (
                    <LightboxPhoto
                      id={shown.id}
                      // What the grid you tapped in already has in hand: a cached blob
                      // in the app, a URL the browser has cached on a share link.
                      lowSrc={
                        srcFor
                          ? srcFor(shown, 'thumbnail')
                          : cachedImage(`/media/${shown.id}/thumbnail?size=thumbnail`)
                      }
                      // The two cache entries this photo is shown from, so neither can
                      // be evicted out from under it while it is on screen. A share
                      // link fetches by URL and has no cache to hold anything in.
                      fullPath={srcFor ? undefined : `/media/${shown.id}/thumbnail`}
                      lowPath={srcFor ? undefined : `/media/${shown.id}/thumbnail?size=thumbnail`}
                      // A video that has not resolved its playback URL yet shows its
                      // still, not a preview render of a file that isn't an image.
                      loadFull={
                        srcFor
                          ? () =>
                              Promise.resolve(
                                srcFor(shown, shown.assetType === 'VIDEO' ? 'thumbnail' : 'preview'),
                              )
                          : () => loadImage(`/media/${shown.id}/thumbnail`)
                      }
                      // The shape of the photo, which is known before any of its
                      // pixels are: it fixes the frame at the size the full-size
                      // rendition will fill, so the small one shown first is shown
                      // at that size too instead of appearing at its own: a few
                      // hundred pixels in the middle of the screen that then jumped
                      // to full size the moment the real photo landed.
                      ratio={shown.width && shown.height ? shown.width / shown.height : null}
                      className="lightbox-img"
                    />
                  )}
                  {here && shown.assetType !== 'VIDEO' && !isDeviceMediaId(shown.id) && !isLocalMode() && (
                    <SharpPiece
                      key={`sharp-${shown.id}`}
                      item={shown}
                      view={view}
                      settling={eased}
                      srcFor={srcFor}
                      onDeepest={(zoom) => {
                        zoomMax.current = zoom;
                      }}
                      onFetching={setFetching}
                    />
                  )}
                </div>
              </div>
            );
          })}
          {item.assetType === 'VIDEO' && !videoUrl && (
            <p className="lightbox-videohint">{t('trip.viewer.videoLoading')}</p>
          )}
          {/* Arrows sit at the vertical centre of the image, not the screen.
              Zoomed in they are in the way of the part you zoomed in on, and
              the drag that would reach them is a pan now — so they fade out
              rather than being taken out of the document, which was a DOM
              change landing on the first frame of the zoom. */}
          {!full && index > 0 && (
            <button
              className={`lightbox-nav lightbox-prev ${zoomed ? 'away' : ''}`}
              aria-label={t('common.previous')}
              onClick={(e) => {
                e.stopPropagation();
                onNavigate(index - 1);
              }}
              // Two fast clicks on the arrow are two pages, not a zoom.
              onDoubleClick={(e) => e.stopPropagation()}
            >
              <Icon name="chevron-left" size={30} />
            </button>
          )}
          {!full && index < items.length - 1 && (
            <button
              className={`lightbox-nav lightbox-next ${zoomed ? 'away' : ''}`}
              aria-label={t('common.next')}
              onClick={(e) => {
                e.stopPropagation();
                onNavigate(index + 1);
              }}
              onDoubleClick={(e) => e.stopPropagation()}
            >
              <Icon name="chevron-right" size={30} />
            </button>
          )}
        </div>
        {/* Nothing but the counter down here now. The two action buttons used
            to live on this line, which is as wide as the photo above it and
            therefore a different width for every photo — they walked around
            the screen as you paged, and on a tall photo they sat inside the
            frame's own drop shadow. They are in the menu at the top instead,
            which is in the same place whatever you are looking at. */}
        {!full && (
          <figcaption className="lightbox-bar">
            <span className="lightbox-count">
              {index + 1} / {items.length}
            </span>
          </figcaption>
        )}
      </figure>

      {/* Every photo in this viewer as a strip of tiles, full width. It stays while the comments are open: the
          sheet lies over it (Mark: it vanished for no reason). */}
      <ViewerStrip
        items={items}
        position={index - (swipeDx || (full ? enterFrom : 0) || 0) / Math.max(1, window.innerWidth)}
        following={swipeDx !== 0 || (full && enterFrom !== null)}
        onNavigate={onNavigate}
        srcFor={srcFor}
      />
      {/* The story, above the strip and the buttons; keyed on the photo, so a story never fades through the next. */}
      {story && <StoryText key={`story-${item.id}`} text={story} />}
      {comments && !onDevice && !commentsShown && (
        <button
          type="button"
          className={`lightbox-comments-btn ${commentCount > 0 ? 'has' : ''}`}
          aria-label={t('trip.viewer.comments')}
          onClick={(e) => {
            e.stopPropagation();
            closeMenu();
            setStoryOpen(false);
            setCommentsOpen(true);
          }}
        >
          <Icon name="comment" size={18} />
          {commentCount > 0 ? commentCount : t('trip.viewer.comment')}
        </button>
      )}
      {reactions && !onDevice && !commentsShown && (
        <ReactionBar
          mediaId={item.id}
          adapter={reactions}
          open={reactionsOpen}
          onOpenChange={changeReactions}
        />
      )}
      {canWriteStory && !commentsShown && !storyShown && (
        <button
          type="button"
          className="lightbox-story-btn"
          aria-label={story ? t('trip.story.edit') : t('trip.story.write')}
          title={story ? t('trip.story.edit') : t('trip.story.write')}
          onClick={(e) => {
            e.stopPropagation();
            closeMenu();
            setReactionsOpen(false);
            setStoryOpen(true);
          }}
        >
          <Icon name="pencil" size={18} />
        </button>
      )}
      {stories && !onDevice && storyShown && (
        <StoryPanel
          key={`story-panel-${item.id}`}
          item={item}
          adapter={stories}
          closing={storyClosing}
          onClose={() => setStoryOpen(false)}
        />
      )}
      {comments && !onDevice && commentsShown && (
        <PhotoCommentsPanel
          closing={commentsClosing}
          target={{ mediaId: item.id }}
          adapter={comments}
          onClose={() => setCommentsOpen(false)}
        />
      )}
    </div>,
    document.body,
  );
}

/**
 * The photo in the viewer, and the reason paging through does not blink.
 *
 * Nothing is put on screen until the browser has actually decoded it. Handing
 * a fresh <img> a URL — even one whose bytes are already cached — leaves it
 * blank for a frame or two while the bitmap is made, and the entrance
 * animation was playing out over exactly that nothing.
 *
 * So the photo on screen stays where it is until its replacement is ready, and
 * only then does it swap, which is also when the animation runs: the element
 * is keyed on the photo, so a new photo is a new element and animates, while
 * the small version quietly becoming the big one is the same element with a
 * different `src` and does not.
 */
function LightboxPhoto({
  id,
  lowSrc,
  loadFull,
  fullPath,
  lowPath,
  ratio,
  className,
}: {
  id: string;
  lowSrc?: string;
  loadFull: () => Promise<string>;
  fullPath?: string;
  lowPath?: string;
  /** Width ÷ height of the photo itself, when the server knows it. */
  ratio?: number | null;
  className?: string;
}) {
  const [frame, setFrame] = useState<{ id: string; src: string } | null>(null);

  // Claimed before a byte is asked for, and held until this photo is off the
  // screen. Without it the object URL the full-size photo lives at was being
  // revoked between arriving and being painted, and the viewer showed the
  // thumbnail for an instant and then nothing at all.
  useEffect(() => {
    const held = [fullPath, lowPath].filter((p): p is string => Boolean(p)).map(retainImage);
    return () => held.forEach((release) => release());
  }, [fullPath, lowPath]);

  useEffect(() => {
    let alive = true;
    let arrived = false;
    // Whatever is already in hand goes up first, once it can be painted — but
    // never over the full-size one, which on a photo that was preloaded can
    // easily be ready first.
    if (lowSrc) {
      void decoded(lowSrc).then((url) => {
        if (alive && !arrived) setFrame({ id, src: url });
      });
    }
    void loadFull()
      .then(decoded)
      .then((url) => {
        if (!alive) return;
        arrived = true;
        setFrame({ id, src: url });
      })
      .catch(() => undefined);
    return () => {
      alive = false;
    };
    // loadFull is rebuilt every render; the photo it points at is `id`.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id, lowSrc]);

  // Both the placeholder and the photo are laid out from the shape, so the
  // frame is the right size from the first frame to the last.
  const shape = ratio
    ? { className: 'has-ratio', style: { '--ar': ratio } as CSSProperties }
    : { className: '', style: undefined };

  // Nothing at all yet: the previous photo is gone and this one has not landed.
  if (!frame) {
    return (
      <div
        className={`${className ?? ''} ${shape.className} img-placeholder img-loading`}
        style={shape.style}
        aria-hidden="true"
      />
    );
  }
  // Keyed on the photo, not the source: a new photo is a new element and plays
  // the entrance, the small one growing into the big one is not.
  return (
    <img
      key={frame.id}
      src={frame.src}
      alt=""
      className={`${className ?? ''} ${shape.className}`}
      style={shape.style}
      decoding="sync"
      // A source that will not paint (a blob that has been revoked, a rendition
      // the server could not fetch) falls back to the small version rather than
      // leaving a black frame. Setting the same src again cannot loop: an
      // unchanged src is not re-requested.
      onError={() => {
        if (lowSrc && frame.src !== lowSrc) setFrame({ id, src: lowSrc });
      }}
    />
  );
}

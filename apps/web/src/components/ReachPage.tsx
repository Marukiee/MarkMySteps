import { geoContains, type GeoPermissibleObjects } from 'd3-geo';
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { PointerEvent as ReactPointerEvent, WheelEvent as ReactWheelEvent } from 'react';
import * as topojson from 'topojson-client';
import type { Trip } from '../api/types';
import { intlLocale, t, type TKey } from '../i18n';
import { AIRPORTS } from '../lib/airports';
import { useBackToClose } from '../lib/backStack';
import { colorForUser, legibleColor } from '../lib/colors';
import { COUNTRY_ID } from '../lib/countryShapes';
import {
  EMPHASIZED,
  STANDARD,
  TOP_Y,
  borderLine,
  buildReachShapes,
  destination,
  landRing,
  reachTurn,
  makeReachPlan,
  mercY,
  pieces,
  popOut,
  reachPercent,
  straightening,
  wrap180,
  type FillShape,
  type LonLat,
  type ReachEnv,
  type ReachPlan,
  type ReachShapes,
  type SeaId,
} from '../lib/reach';
import { Flag } from './Flag';
import { Icon } from './Icon';
import './reach.css';

/*
 * How far the trip would have taken you in one straight line, after Reach.kt on Android and ReachView.swift on iOS
 * (Mark, December 2026). A tap on the kilometres under the cover opens this page. The route straightens into one
 * great circle aimed at a real city, the camera zooms out, and the line sweeps round once like the leg of a pair of
 * compasses, its tip drawing the circle of every place the same distance away. Well-known cities on that circle get
 * a label to tap.
 *
 * Drawn by hand on one canvas rather than with the trip's map, so line, circle and camera move as one. Everything
 * on screen is a pure function of the time (drawReach), so the frame loop only runs while something moves and rests
 * once everything stands still.
 */

/* ---- The world: land, borders and which country a point is in ---- */

type Topo = Parameters<typeof topojson.feature>[0];
type LandTopology = Topo & { objects: { land: Parameters<typeof topojson.feature>[1] } };
type CountriesTopology = Topo & { objects: { countries: NonNullable<Parameters<typeof topojson.mesh>[1]> } };

interface CountryFeature {
  id?: string | number;
  type: string;
  geometry: unknown;
  properties: unknown;
}

interface Base {
  land110: LonLat[][];
  /** The edges two countries share (the coast is the land's own edge already). */
  borders: LonLat[][];
  countries: CountryFeature[];
}

/** The codes the old COUNTRY_ID table keeps for countries that no longer exist: skipped, so 276 is DE, 826 is GB. */
const LEGACY_CODES = new Set(['CS', 'DD', 'DY', 'FX', 'HV', 'NH', 'RH', 'SU', 'TP', 'UK', 'VD', 'YD', 'YU']);
const CODE_OF_ID = new Map<string, string>();
for (const [code, id] of Object.entries(COUNTRY_ID)) {
  if (!LEGACY_CODES.has(code) && !CODE_OF_ID.has(id)) CODE_OF_ID.set(id, code.toLowerCase());
}

interface GeoGeometry {
  type: string;
  coordinates: unknown;
}

function ringsOf(topo: LandTopology): LonLat[][] {
  const land = topojson.feature(topo, topo.objects.land) as unknown as {
    features?: { geometry: GeoGeometry }[];
    geometry?: GeoGeometry;
  };
  const geometries = land.features?.map((f) => f.geometry) ?? (land.geometry ? [land.geometry] : []);
  const out: LonLat[][] = [];
  for (const g of geometries) {
    if (g.type === 'Polygon') out.push(...(g.coordinates as LonLat[][]));
    if (g.type === 'MultiPolygon') for (const part of g.coordinates as LonLat[][][]) out.push(...part);
  }
  return out;
}

let basePromise: Promise<Base> | null = null;
let land50Promise: Promise<LonLat[][]> | null = null;

/** The coarse land, the borders and the countries, loaded when the page first opens and kept after. */
function loadBase(): Promise<Base> {
  basePromise ??= Promise.all([
    import('world-atlas/land-110m.json'),
    import('world-atlas/countries-110m.json'),
  ]).then(([land, countries]) => {
    const countriesTopo = countries.default as unknown as CountriesTopology;
    const borderMesh = topojson.mesh(countriesTopo, countriesTopo.objects.countries, (a, b) => a !== b) as unknown as {
      coordinates: LonLat[][];
    };
    const all = topojson.feature(countriesTopo, countriesTopo.objects.countries) as unknown as {
      features: CountryFeature[];
    };
    return {
      land110: ringsOf(land.default as unknown as LandTopology),
      borders: borderMesh.coordinates,
      countries: all.features,
    };
  });
  return basePromise;
}

/** The detailed land, only when the map is zoomed in far enough to show it. */
function loadLand50(): Promise<LonLat[][]> {
  land50Promise ??= import('world-atlas/land-50m.json').then((m) => ringsOf(m.default as unknown as LandTopology));
  return land50Promise;
}

/** Zoomed in past this many pixels per world width the detailed land is worth its weight. */
const FINE_ABOVE = 2600;

/** Land as one path, and how far it reaches either side of its world (in map widths): which copies are in view. */
interface Land {
  path: Path2D;
  minX: number;
  maxX: number;
}

interface World {
  land110: Land;
  land50: Land | null;
  borders: Path2D;
}

function landPath(rings: LonLat[][], lon0: number): Land {
  const path = new Path2D();
  let minX = -0.51;
  let maxX = 0.51;
  for (const ring of rings) {
    const pts = landRing(ring, lon0);
    if (!pts) continue;
    path.moveTo(pts[0]!, pts[1]!);
    for (let i = 1; i < pts.length / 2; i++) path.lineTo(pts[2 * i]!, pts[2 * i + 1]!);
    path.closePath();
    for (let i = 0; i < pts.length; i += 2) {
      minX = Math.min(minX, pts[i]!);
      maxX = Math.max(maxX, pts[i]!);
    }
  }
  return { path, minX, maxX };
}

function buildWorld(base: Base, lon0: number): World {
  const borders = new Path2D();
  for (const line of base.borders) {
    for (const pc of borderLine(line, lon0)) {
      borders.moveTo(pc[0]!, pc[1]!);
      for (let i = 1; i < pc.length / 2; i++) borders.lineTo(pc[2 * i]!, pc[2 * i + 1]!);
    }
  }
  return { land110: landPath(base.land110, lon0), land50: null, borders };
}

function fillPath(shape: FillShape): Path2D {
  const path = new Path2D();
  for (const sub of shape.subpaths) {
    path.moveTo(sub[0]!, sub[1]!);
    for (let i = 1; i < sub.length / 2; i++) path.lineTo(sub[2 * i]!, sub[2 * i + 1]!);
    path.closePath();
  }
  return path;
}

const SEA_KEY: Record<SeaId, TKey> = {
  arctic: 'trip.reach.sea.arctic',
  southern: 'trip.reach.sea.southern',
  mediterranean: 'trip.reach.sea.mediterranean',
  black: 'trip.reach.sea.black',
  baltic: 'trip.reach.sea.baltic',
  north: 'trip.reach.sea.north',
  gulfMexico: 'trip.reach.sea.gulfMexico',
  caribbean: 'trip.reach.sea.caribbean',
  red: 'trip.reach.sea.red',
  persianGulf: 'trip.reach.sea.persianGulf',
  atlantic: 'trip.reach.sea.atlantic',
  southChina: 'trip.reach.sea.southChina',
  indian: 'trip.reach.sea.indian',
  pacific: 'trip.reach.sea.pacific',
};

/** What the plan asks of the outside: the country under a point, and the words. */
function makeEnv(base: Base): ReachEnv {
  let names: Intl.DisplayNames | null = null;
  return {
    countryAt: ([lon, lat]) => {
      for (const feature of base.countries) {
        if (!geoContains(feature as unknown as GeoPermissibleObjects, [lon, lat])) continue;
        // A shape without an id (N. Cyprus, Somaliland) is a place without a flag.
        return CODE_OF_ID.get(String(feature.id)) ?? null;
      }
      return null;
    },
    countryName: (code) => {
      try {
        names ??= new Intl.DisplayNames([intlLocale()], { type: 'region' });
        return names.of(code.toUpperCase()) ?? code.toUpperCase();
      } catch {
        return code.toUpperCase();
      }
    },
    seaName: (id) => t(SEA_KEY[id]),
    away: (km, city) => t('trip.reach.away', { km: km.toLocaleString(intlLocale()), city }),
  };
}

/* ---- Colours ---- */

const SEA_LIGHT = '#C8CBC8';
const SEA_DARK = '#14181C';

function rgbOf(css: string): [number, number, number] {
  const hex = /^#?([0-9a-f]{6})$/i.exec(css.trim());
  if (hex) {
    const n = parseInt(hex[1]!, 16);
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  }
  const hsl = /hsl\(\s*([\d.]+)[\s,]+([\d.]+)%[\s,]+([\d.]+)%/i.exec(css);
  if (hsl) {
    const h = Number(hsl[1]);
    const sat = Number(hsl[2]) / 100;
    const l = Number(hsl[3]) / 100;
    const a = sat * Math.min(l, 1 - l);
    const f = (n: number) => {
      const k = (n + h / 30) % 12;
      return (l - a * Math.max(-1, Math.min(k - 3, 9 - k, 1))) * 255;
    };
    return [f(0), f(8), f(4)];
  }
  return [128, 128, 128];
}

function luminance([r, g, b]: [number, number, number]): number {
  const lin = (v: number) => {
    const c = v / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b);
}

function contrast(a: [number, number, number], b: [number, number, number]): number {
  const la = luminance(a) + 0.05;
  const lb = luminance(b) + 0.05;
  return Math.max(la, lb) / Math.min(la, lb);
}

/* ---- Drawing ---- */

interface Rect {
  l: number;
  t: number;
  r: number;
  b: number;
}

const rectOf = (x: number, y: number, w: number, h: number): Rect => ({ l: x, t: y, r: x + w, b: y + h });
const inflate = (r: Rect, d: number): Rect => ({ l: r.l - d, t: r.t - d, r: r.r + d, b: r.b + d });
const overlaps = (a: Rect, b: Rect) => a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
const contains = (r: Rect, x: number, y: number) => x >= r.l && x < r.r && y >= r.t && y < r.b;

interface Hit {
  rect: Rect;
  spot: number;
}

interface Ready {
  plan: ReachPlan;
  shapes: ReachShapes;
  world: World;
  base: Base;
  fills: { path: Path2D; evenOdd: boolean }[] | null;
}

/** Everything the drawing reads and the gestures write. Mutable on purpose: a frame never waits for React. */
interface Live {
  ctx: CanvasRenderingContext2D | null;
  ready: Ready | null;
  /** When the story began (performance.now). */
  t0: number;
  reduced: boolean;
  chosen: number;
  aimFrom: number;
  aimTo: number;
  aimAt: number;
  /** Swiped sideways the map goes on round the world, so the whole circle can be seen; in world widths. */
  panBase: number;
  /** And up and down, as far as the world goes (Mark: the map would not move up or down); in world widths too. */
  panYBase: number;
  flingSpeed: number;
  flingSpeedY: number;
  flingAt: number;
  /** How far down and up the map may be moved, as the drawing works it out: as far as the world goes. */
  downTo: number;
  upTo: number;
  /** Once swiped, labels stay on the side they have and may run off the edges. */
  panned: boolean;
  /** Which side of its dot each label went to (-1: no room), worked out once on the settled map and kept. */
  sides: Map<string, number>;
  hits: Hit[];
  scale: number;
  w: number;
  h: number;
  dpr: number;
  /** The part of the screen the map has to itself: the panel takes the rest. */
  mapW: number;
  mapBottom: number;
  safeTop: number;
  dark: boolean;
  lineCss: string;
  lineRgb: [number, number, number];
  family: string;
  land50Wanted: boolean;
  /** The panel is in place and measured: until then there is nothing to lay the map out against. */
  laidOut: boolean;
  tickUntil: number;
  raf: number;
  /** Runs the frame loop for this many more seconds. */
  kick: (seconds: number) => void;
}

const FLING_TAU = 0.35;
const AIM_MS = 650;

/** How long the line takes to turn: as before up to half a circle, longer the further it goes round. */
const aimMs = (s: Live): number => AIM_MS * Math.max(1, Math.abs(s.aimTo - s.aimFrom) / 180);

const aimOf = (s: Live, now: number): number => {
  const k = Math.min(1, Math.max(0, (now - s.aimAt) / aimMs(s)));
  return s.aimFrom + (s.aimTo - s.aimFrom) * EMPHASIZED(k);
};

const flingOffset = (s: Live, now: number, speed = s.flingSpeed): number => {
  const dt = Math.max(0, (now - s.flingAt) / 1000);
  return speed * FLING_TAU * (1 - Math.exp(-dt / FLING_TAU));
};

const clampY = (s: Live, y: number): number => Math.min(Math.max(y, s.downTo), Math.max(s.downTo, s.upTo));

const clamp01 = (v: number) => Math.min(1, Math.max(0, v));

function pillPath(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, h: number): void {
  const r = h / 2;
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r);
  ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
}

function dotAt(ctx: CanvasRenderingContext2D, x: number, y: number, r: number, color: string): void {
  ctx.fillStyle = color;
  ctx.beginPath();
  ctx.arc(x, y, Math.max(0, r), 0, Math.PI * 2);
  ctx.fill();
}

/** One frame of the page at time `now` (performance.now): a pure function of the state and the clock. */
function drawReach(s: Live, now: number): void {
  const ctx = s.ctx;
  if (!ctx) return;
  const W = s.w;
  const H = s.h;
  ctx.setTransform(s.dpr, 0, 0, s.dpr, 0, 0);
  ctx.globalAlpha = 1;
  ctx.fillStyle = s.dark ? SEA_DARK : SEA_LIGHT;
  ctx.fillRect(0, 0, W, H);
  const ready = s.ready;
  if (!ready || !s.laidOut) return;
  const { plan, shapes, world, fills } = ready;
  const dark = s.dark;
  const lon0 = plan.start[0];
  const landColor = dark ? '#262C33' : '#F0EFE8';
  const borderColor = dark ? '#353D46' : '#D9D5CA';
  const line = s.lineCss;
  const ring = dark ? '#14181C' : '#FFFFFF';
  const pillBg = dark ? '#232A31' : '#FFFFFF';
  const pillInk = dark ? '#F2EDE4' : '#1E2A33';

  const p = s.reduced ? plan.length : Math.min((now - s.t0) / 1000, plan.length);
  const phase = (start: number, length: number, ease: (x: number) => number = STANDARD) => ease(clamp01((p - start) / length));
  // Out to the whole circle while the route straightens (most of the way together), then the compasses go round.
  const camera = phase(0.4, 1.2, EMPHASIZED);
  const straighten = phase(0.7, 1.1);
  const sweepAt = 1.95;
  const sweep = plan.everywhere ? 0 : phase(sweepAt, 1.5);
  const fillF = clamp01((p - (sweepAt + 1.35)) / 0.45);
  const endAt = plan.endAt;
  const endPop = clamp01((p - endAt) / 0.35);
  const run = plan.everywhere ? clamp01((p - sweepAt) / plan.runSeconds) : 0;
  const aim = aimOf(s, now);
  const rawPan = s.panBase + flingOffset(s, now);
  const pan = rawPan - Math.round(rawPan);

  const mapW = s.mapW;
  const mapBottom = s.mapBottom;
  const focus = { l: 28, t: s.safeTop + 72, r: mapW - 28, b: mapBottom - 28 };
  const fw = Math.max(40, focus.r - focus.l);
  const fh = Math.max(40, focus.b - focus.t);
  const fx = focus.l + fw / 2;
  const fy = focus.t + fh / 2;

  const fit = (b: { x0: number; y0: number; x1: number; y1: number }, maxS: number) => {
    const bw = Math.max(b.x1 - b.x0, 1e-6);
    const bh = Math.max(b.y1 - b.y0, 1e-6);
    // At least as tall as the map, so the world never ends above or below it.
    const sc = Math.max(Math.min(fw / bw, fh / bh, maxS), mapBottom / (2 * TOP_Y));
    let cy = (b.y0 + b.y1) / 2;
    const top = cy + fy / sc;
    const bottom = cy - (mapBottom - fy) / sc;
    if (top > TOP_Y) cy -= top - TOP_Y;
    else if (bottom < -TOP_Y) cy += -TOP_Y - bottom;
    return { x: (b.x0 + b.x1) / 2, y: cy, s: sc };
  };
  const a = fit(shapes.before, fw / 0.004);
  const b = fit(shapes.after, fw / 0.004);
  const sc = Math.exp(Math.log(a.s) + (Math.log(b.s) - Math.log(a.s)) * camera);
  // The centre moves with the zoom, so what is in view stays put on the way out.
  const wt = Math.abs(a.s - b.s) < 1e-6 ? camera : (1 / a.s - 1 / sc) / (1 / a.s - 1 / b.s);
  const camX = a.x + (b.x - a.x) * wt + pan;
  // Up and down only as far as the world goes, as in fit: no grey above the top of the map or below its foot.
  const baseY = a.y + (b.y - a.y) * wt;
  s.downTo = -TOP_Y + (mapBottom - fy) / sc - baseY;
  s.upTo = Math.max(s.downTo, TOP_Y - fy / sc - baseY);
  const camY = baseY + clampY(s, s.panYBase + flingOffset(s, now, s.flingSpeedY));
  s.scale = sc;
  const sx = (x: number) => (x - camX) * sc + fx;
  const sy = (y: number) => (camY - y) * sc + fy;
  const left = camX - fx / sc;
  const right = camX + (W - fx) / sc;
  const copies = [-2, -1, 0, 1, 2].filter((k) => k + 0.75 > left && k - 0.75 < right);

  // The world: the detailed land once zoomed in, the coarse one while it is still small.
  let land = world.land110;
  if (sc > FINE_ABOVE) {
    if (world.land50) land = world.land50;
    else s.land50Wanted = true;
  }
  ctx.fillStyle = landColor;
  ctx.strokeStyle = borderColor;
  ctx.lineWidth = 0.8 / sc;
  for (const k of [-2, -1, 0, 1, 2]) {
    if (k + land.minX >= right || k + land.maxX <= left) continue;
    ctx.save();
    ctx.translate(sx(k), sy(0));
    ctx.scale(sc, -sc);
    ctx.fill(land.path);
    ctx.stroke(world.borders);
    ctx.restore();
  }

  const tracePieces = (ps: number[][], k: number, close: boolean) => {
    for (const pc of ps) {
      for (let i = 0; i < pc.length / 2; i++) {
        const x = sx(pc[2 * i]! + k);
        const y = sy(pc[2 * i + 1]!);
        if (i === 0) ctx.moveTo(x, y);
        else ctx.lineTo(x, y);
      }
      if (close) ctx.closePath();
    }
  };
  const stroke = (ps: number[][], color: string, width: number, alpha: number) => {
    ctx.beginPath();
    for (const k of copies) tracePieces(ps, k, false);
    ctx.strokeStyle = color;
    ctx.lineWidth = width;
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    ctx.globalAlpha = alpha;
    ctx.stroke();
    ctx.globalAlpha = 1;
  };

  // The circle: filled as the leg goes round (or once closed, round a pole), the rim its tip draws.
  if (fills && sweep > 0) {
    if (!shapes.wraps && sweep < 1) {
      const steps = Math.max(2, Math.ceil(360 * sweep));
      const wedge = pieces(steps + 1 + 2 * 48, lon0, (i) => {
        if (i < 48) return destination(plan.start, plan.bearing, (plan.theta * i) / 48);
        if (i <= 48 + steps) return destination(plan.start, plan.bearing + (360 * sweep * (i - 48)) / steps, plan.theta);
        return destination(plan.start, plan.bearing + 360 * sweep, plan.theta * (1 - (i - 48 - steps) / 48));
      });
      ctx.fillStyle = line;
      ctx.globalAlpha = 0.16;
      for (const k of copies) {
        for (const pc of wedge) {
          ctx.beginPath();
          tracePieces([pc], k, true);
          ctx.fill();
        }
      }
      ctx.globalAlpha = 1;
    }
    const f = shapes.wraps ? fillF : sweep >= 1 ? 1 : 0;
    if (f > 0) {
      ctx.fillStyle = line;
      ctx.globalAlpha = 0.16 * f;
      for (const k of copies) {
        if (k < -1 || k > 1) continue;
        const shape = fills[k + 1]!;
        ctx.save();
        ctx.translate(sx(0), sy(0));
        ctx.scale(sc, -sc);
        ctx.fill(shape.path, shape.evenOdd ? 'evenodd' : 'nonzero');
        ctx.restore();
      }
      ctx.globalAlpha = 1;
    }
    const drawn = Math.min(360, Math.max(1, Math.floor(360 * sweep)));
    const rimNow = pieces(drawn + 1, lon0, (i) => destination(plan.start, plan.bearing + (360 * sweep * i) / drawn, plan.theta));
    stroke(rimNow, line, 2.4, 0.95);
  }
  if (plan.everywhere && run > 0) {
    ctx.fillStyle = line;
    ctx.globalAlpha = 0.12 * Math.min(1, run * 3);
    ctx.fillRect(0, 0, W, H);
    ctx.globalAlpha = 1;
  }

  // The line: the route straightening, then the leg of the compasses going round, then aimed at the chosen place.
  const n = plan.from.length;
  const lineSteps = Math.max(48, Math.min(600, Math.floor(plan.theta / (Math.PI / 180) / 1.5)));
  let lineNow: number[][];
  if (sweep >= 1 && !plan.everywhere) {
    lineNow = pieces(lineSteps + 1, lon0, (i) => destination(plan.start, aim, (plan.theta * i) / lineSteps));
  } else if (sweep <= 0) {
    lineNow = pieces(n, lon0, (i) => (straighten >= 1 ? plan.to[i]! : straightening(plan, i, straighten)));
  } else {
    const bNow = plan.bearing + 360 * sweep;
    lineNow = pieces(lineSteps + 1, lon0, (i) => destination(plan.start, bNow, (plan.theta * i) / lineSteps));
  }
  stroke(lineNow, line, 3.4, 1);

  // Labels: kept apart, on the map's free side of their dot, nothing over another.
  const placed: Rect[] = [];
  // The dots themselves: no label over one, but a label may sit right beside it.
  const dots: Rect[] = [];
  const bounds: Rect = { l: 8, t: s.safeTop + 64, r: mapW - 8, b: mapBottom - 10 };
  const boundsMid = (bounds.l + bounds.r) / 2;
  // Every copy of the world in view, nearest the middle first; a little past the edges too, so a label slides out
  // with the map. Only the nearest one, and a label jumped to the next copy or went as a dot neared the seam (Mark).
  const screensOf = (ll: LonLat): { x: number; y: number }[] => {
    const x = wrap180(ll[0] - lon0) / 360;
    const y = mercY(ll[1]);
    const margin = 220;
    const out: { x: number; y: number }[] = [];
    for (let k = -2; k <= 2; k++) {
      const pt = { x: sx(x + k), y: sy(y) };
      if (pt.x < bounds.l - margin || pt.x > bounds.r + margin || pt.y < bounds.t - margin || pt.y > bounds.b + margin) continue;
      out.push(pt);
    }
    return out.sort((a, b) => Math.abs(a.x - boundsMid) - Math.abs(b.x - boundsMid));
  };
  const screenOf = (ll: LonLat): { x: number; y: number } | null => screensOf(ll)[0] ?? null;
  // East or west of the start on the map with the start in the middle, wherever the map is swiped to.
  const eastOf = (ll: LonLat): boolean => wrap180(ll[0] - lon0) >= 0;
  const white: [number, number, number] = [255, 255, 255];
  const ink: [number, number, number] = [0x1e, 0x2a, 0x33];
  // Home, where the line starts, in the trip's own colour: not one of the places round the circle.
  const homeInk = contrast(s.lineRgb, white) >= contrast(s.lineRgb, ink) ? '#FFFFFF' : '#1E2A33';
  const hits: Hit[] = [];
  const family = s.family;
  const lineH = 16;

  const label = (
    text: string,
    at: { x: number; y: number },
    grow: number,
    outward: boolean,
    dot: number,
    crowd: boolean,
    home: boolean,
    place: number | null,
    east: boolean,
  ) => {
    if (grow <= 0) return;
    const kept = s.sides.get(text);
    if (kept === -1) return;
    // Above or below the map, swiped up or down: its side is worked out once it comes into view, and one that has its
    // side slides out with the map.
    if (kept === undefined && (at.y < bounds.t || at.y > bounds.b)) return;
    // Decided once, as soon as it is fully there, swiped or not; after that every label keeps its side.
    const decide = kept === undefined && grow >= 1 && p >= 1.8;
    // A city only where there is room for it: not on top of another dot or under a label.
    if (
      kept === undefined &&
      crowd &&
      (dots.some((d) => Math.hypot((d.l + d.r) / 2 - at.x, (d.t + d.b) / 2 - at.y) < 44) ||
        placed.some((r) => contains(inflate(r, dot), at.x, at.y)))
    ) {
      if (decide) s.sides.set(text, -1);
      return;
    }
    ctx.font = `${home ? 700 : 600} 13px ${family}`;
    const pw = ctx.measureText(text).width + 20;
    const ph = lineH + 10;
    const gap = 10;
    const rightFirst = east === outward;
    const tries = [
      { x: at.x + gap, y: at.y - ph / 2 },
      { x: at.x - gap - pw, y: at.y - ph / 2 },
      { x: at.x - pw / 2, y: at.y - gap - ph },
      { x: at.x - pw / 2, y: at.y + gap },
    ];
    // Home always above its dot.
    const order = home ? [2] : rightFirst ? [0, 1, 2, 3] : [1, 0, 2, 3];
    const rectFor = (i: number) => rectOf(tries[i]!.x, tries[i]!.y, pw, ph);
    let side: number | null | undefined = kept;
    if (side === undefined) {
      // Within the screen's sides first, if the dot is on screen; with no room there, the usual side anyway, to
      // slide in with the map. Only nothing free at all keeps a label away: a dot at the edge was given no room and
      // so stayed hidden once swiped into view (Ulaanbaatar).
      const onScreen = at.x >= bounds.l && at.x <= bounds.r;
      const fits = (i: number, edges: boolean): boolean => {
        const r = rectFor(i);
        return (
          (!edges || s.panned || !onScreen || (r.l >= bounds.l && r.r <= bounds.r)) &&
          r.t >= bounds.t &&
          r.b <= bounds.b &&
          !placed.some((o) => overlaps(inflate(o, 4), r)) &&
          !dots.some((o) => overlaps(o, r))
        );
      };
      side = order.find((i) => fits(i, true)) ?? order.find((i) => fits(i, false)) ?? (home ? 2 : null);
    }
    if (decide) s.sides.set(text, side ?? -1);
    if (side === null) return;
    const r = rectFor(side);
    placed.push(r);
    if (dot > 0) dots.push(rectOf(at.x - dot, at.y - dot, 2 * dot, 2 * dot));
    if (place !== null && grow >= 1) {
      hits.push({
        rect: inflate({ l: Math.min(r.l, at.x - dot), t: Math.min(r.t, at.y - dot), r: Math.max(r.r, at.x + dot), b: Math.max(r.b, at.y + dot) }, 6),
        spot: place,
      });
    }
    const g = popOut(grow);
    if (dot > 0) {
      dotAt(ctx, at.x, at.y, dot * g, ring);
      dotAt(ctx, at.x, at.y, (dot - 2) * g, line);
    }
    const ax = (r.l + r.r) / 2 > at.x ? r.l : r.r;
    const ay = (r.t + r.b) / 2;
    const k = 0.7 + 0.3 * g;
    ctx.save();
    ctx.translate(ax, ay);
    ctx.scale(k, k);
    ctx.translate(-ax, -ay);
    ctx.globalAlpha = Math.min(1, grow * 1.6);
    ctx.fillStyle = home ? line : pillBg;
    pillPath(ctx, r.l, r.t, pw, ph);
    ctx.fill();
    ctx.fillStyle = home ? homeInk : pillInk;
    ctx.textBaseline = 'middle';
    ctx.textAlign = 'left';
    ctx.fillText(text, r.l + 10, r.t + ph / 2 + 0.5);
    ctx.restore();
  };

  // The start, where the line begins.
  for (const startAt of screensOf(plan.start)) {
    dotAt(ctx, startAt.x, startAt.y, 7, ring);
    dotAt(ctx, startAt.x, startAt.y, 5, line);
    dots.push(rectOf(startAt.x - 7, startAt.y - 7, 14, 14));
    if (plan.startName) label(plan.startName, startAt, 1, false, 0, false, true, null, false);
  }
  // Round the world: a dot runs the line, lap after lap, to where it ends.
  if (plan.everywhere && run > 0 && run < 1) {
    const at = screenOf(destination(plan.start, plan.bearing, plan.theta * STANDARD(run)));
    if (at) {
      dotAt(ctx, at.x, at.y, 8, ring);
      dotAt(ctx, at.x, at.y, 6, line);
    }
  }
  // Where the line ends: the place it points at. Turning to another one the line just swings over to its dot,
  // with no dot of its own at the tip.
  const spots = plan.spots;
  const target = spots[s.chosen] ?? spots[0]!;
  if (endPop > 0) {
    const tip = screenOf(plan.end);
    if (tip) {
      ctx.globalAlpha = 0.25 * (1 - endPop);
      dotAt(ctx, tip.x, tip.y, 8 + 20 * endPop, line);
      ctx.globalAlpha = 1;
    }
    for (const at of screensOf(target.at)) label(target.name, at, endPop, true, 8, false, false, s.chosen, eastOf(target.at));
  }
  // The other places round the circle, one after the other, each one to tap.
  spots.forEach((sp, i) => {
    if (i === s.chosen) return;
    const g = i === 0 ? endPop : clamp01((p - (endAt + 0.25 + 0.12 * (i - 1))) / 0.35);
    for (const at of screensOf(sp.at)) label(sp.name, at, g, true, 6, true, false, i, eastOf(sp.at));
  });
  s.hits = hits;
}

/* ---- The page ---- */

const DEV_KM = ((): number | null => {
  const env = (import.meta as unknown as { env?: { DEV?: boolean } }).env;
  if (!env?.DEV) return null;
  const wanted = Number(new URLSearchParams(window.location.search).get('reachKm'));
  return Number.isFinite(wanted) && wanted > 0 ? wanted : null;
})();

const CLOSE_MS = 380;
/** A movement under this many pixels is still a tap. */
const TAP_SLOP = 8;


/**
 * The km page as an overlay on the trip page. It animates itself in and out and tells the trip page when it is gone
 * (`onClose`), so the trip page only decides whether it is open. Browser back, Escape and the arrow all go through
 * history, as every other layer here (useBackToClose).
 */
export default function ReachPage({
  trip,
  coords,
  km,
  city,
  onClose,
}: {
  trip: Trip;
  /** The trip's route as [lng, lat], or its stops when there is no route. */
  coords: [number, number][];
  km: number;
  /** A city trip (cityTrip in lib/reach.ts) with its home as first point: the line runs from home to the city. */
  city?: { name: string; at: [number, number]; home: [number, number]; km: number };
  onClose: () => void;
}) {
  const rootRef = useRef<HTMLDivElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const sheetRef = useRef<HTMLDivElement>(null);
  const safeRef = useRef<HTMLDivElement>(null);
  const [plan, setPlan] = useState<ReachPlan | null>(null);
  const [chosen, setChosen] = useState(0);
  const [closing, setClosing] = useState(false);
  const closingRef = useRef(false);
  const closeTimer = useRef<number | null>(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;
  // What the page was opened with: it does not follow later changes of the trip underneath.
  // A city trip goes from home to the city (a test's own kilometres still go the trip's way).
  const input = useRef({ coords, km: DEV_KM ?? Math.round(km), city: DEV_KM === null ? city : undefined, color: trip.color ?? colorForUser(trip.ownerId) });

  const live = useRef<Live>({
    ctx: null,
    ready: null,
    t0: 0,
    reduced: false,
    chosen: 0,
    aimFrom: 0,
    aimTo: 0,
    aimAt: 0,
    panBase: 0,
    panYBase: 0,
    flingSpeed: 0,
    flingSpeedY: 0,
    flingAt: 0,
    downTo: 0,
    upTo: 0,
    panned: false,
    sides: new Map(),
    hits: [],
    scale: 1000,
    w: 0,
    h: 0,
    dpr: 1,
    mapW: 0,
    mapBottom: 0,
    safeTop: 0,
    dark: false,
    lineCss: '#e8613c',
    lineRgb: [232, 97, 60],
    family: 'sans-serif',
    land50Wanted: false,
    laidOut: false,
    tickUntil: 0,
    raf: 0,
    kick: () => undefined,
  });

  // The frame loop: draws while something moves, then rests.
  useEffect(() => {
    const s = live.current;
    const canvas = canvasRef.current;
    s.ctx = canvas?.getContext('2d') ?? null;
    s.reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const tick = () => {
      s.raf = 0;
      const now = performance.now();
      drawReach(s, now);
      // The detailed land is built the first time the map is zoomed in far enough to want it.
      if (s.land50Wanted && s.ready && !s.ready.world.land50) {
        s.land50Wanted = false;
        const ready = s.ready;
        void loadLand50().then((rings) => {
          if (s.ready !== ready) return;
          ready.world.land50 = landPath(rings, ready.plan.start[0]);
          s.kick(0.05);
        });
      }
      if (now < s.tickUntil) s.raf = requestAnimationFrame(tick);
    };
    s.kick = (seconds) => {
      s.tickUntil = Math.max(s.tickUntil, performance.now() + seconds * 1000);
      if (!s.raf) s.raf = requestAnimationFrame(tick);
    };
    return () => {
      cancelAnimationFrame(s.raf);
      s.raf = 0;
      s.kick = () => undefined;
    };
  }, []);

  // Closing: slide out, then tell the trip page. Reached only through history (back gesture, arrow, Escape).
  const finish = useCallback(() => {
    if (closingRef.current) return;
    closingRef.current = true;
    setClosing(true);
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    closeTimer.current = window.setTimeout(() => onCloseRef.current(), reduced ? 0 : CLOSE_MS);
  }, []);
  useBackToClose('reach', finish);
  useEffect(
    () => () => {
      if (closeTimer.current) window.clearTimeout(closeTimer.current);
    },
    [],
  );
  const goBack = useCallback(() => window.history.back(), []);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') goBack();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [goBack]);

  // Colours follow the theme, and the labels' font once it is there.
  useEffect(() => {
    const s = live.current;
    const apply = () => {
      s.dark = document.documentElement.dataset.theme === 'dark';
      s.lineCss = legibleColor(input.current.color, s.dark);
      s.lineRgb = rgbOf(s.lineCss);
      s.family = getComputedStyle(document.documentElement).getPropertyValue('--font-brand').trim() || 'sans-serif';
      s.kick(0.05);
    };
    apply();
    window.addEventListener('mms-theme', apply);
    void document.fonts?.load(`700 13px ${s.family}`).then(apply, () => undefined);
    return () => window.removeEventListener('mms-theme', apply);
  }, []);

  // The plan and the world are worked out once the data is in; the story starts then.
  useEffect(() => {
    let alive = true;
    const s = live.current;
    void (async () => {
      const base = await loadBase();
      if (!alive) return;
      const airports = AIRPORTS.filter((a) => a.size === 'L' || a.size === 'M');
      const c = input.current.city;
      const made = c
        ? makeReachPlan(c.km, [c.home, c.at], airports, makeEnv(base), c)
        : makeReachPlan(input.current.km, input.current.coords, airports, makeEnv(base));
      if (!made) {
        goBack();
        return;
      }
      const shapes = buildReachShapes(made);
      const world = buildWorld(base, made.start[0]);
      s.ready = {
        plan: made,
        shapes,
        world,
        base,
        fills: shapes.fills ? shapes.fills.map((f) => ({ path: fillPath(f), evenOdd: f.evenOdd })) : null,
      };
      s.sides.clear();
      s.chosen = 0;
      s.aimFrom = made.bearing;
      s.aimTo = made.bearing;
      s.aimAt = 0;
      s.t0 = performance.now();
      setPlan(made);
      s.kick(made.length + 0.3);
    })();
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // The canvas fills the page at the screen's own sharpness; the panel decides how much of it is the map's.
  useLayoutEffect(() => {
    const s = live.current;
    const measure = () => {
      const root = rootRef.current;
      const canvas = canvasRef.current;
      if (!root || !canvas) return;
      const dpr = Math.min(window.devicePixelRatio || 1, 3);
      const w = root.clientWidth;
      const h = root.clientHeight;
      s.w = w;
      s.h = h;
      s.dpr = dpr;
      const cw = Math.round(w * dpr);
      const ch = Math.round(h * dpr);
      if (canvas.width !== cw) canvas.width = cw;
      if (canvas.height !== ch) canvas.height = ch;
      const sheet = sheetRef.current;
      const wide = window.matchMedia('(min-width: 901px)').matches;
      if (sheet && wide) {
        s.mapW = Math.max(200, w - sheet.offsetWidth);
        s.mapBottom = h;
      } else if (sheet) {
        s.mapW = w;
        s.mapBottom = sheet.offsetTop;
      } else {
        s.mapW = w;
        s.mapBottom = h * 0.6;
      }
      s.safeTop = safeRef.current?.offsetHeight ?? 0;
      if (sheet && !s.laidOut) {
        // The story starts once there is a map to lay out: the first frame of it is the first the person sees.
        s.laidOut = true;
        s.t0 = performance.now();
        s.kick((s.ready?.plan.length ?? 0) + 0.3);
      }
      s.kick(0.05);
    };
    measure();
    const observer = new ResizeObserver(measure);
    if (rootRef.current) observer.observe(rootRef.current);
    if (sheetRef.current) observer.observe(sheetRef.current);
    window.addEventListener('resize', measure);
    return () => {
      observer.disconnect();
      window.removeEventListener('resize', measure);
    };
  }, [plan]);

  /* ---- Gestures ---- */

  const choose = useCallback((i: number) => {
    const s = live.current;
    const ready = s.ready;
    if (!ready || i === s.chosen) return;
    const spot = ready.plan.spots[i];
    if (!spot) return;
    const now = performance.now();
    const from = aimOf(s, now);
    s.chosen = i;
    s.aimFrom = from;
    s.aimTo = from + reachTurn(ready.plan, from, spot.bearing);
    s.aimAt = now;
    setChosen(i);
    s.kick(aimMs(s) / 1000 + 0.05);
  }, []);

  const drag = useRef<{
    id: number;
    x0: number;
    y0: number;
    lastX: number;
    lastY: number;
    moved: boolean;
    samples: { t: number; x: number; y: number }[];
  } | null>(null);

  const beginPan = () => {
    const s = live.current;
    const now = performance.now();
    const raw = s.panBase + flingOffset(s, now);
    s.panBase = raw - Math.round(raw);
    s.panYBase = clampY(s, s.panYBase + flingOffset(s, now, s.flingSpeedY));
    s.flingSpeed = 0;
    s.flingSpeedY = 0;
    s.panned = true;
  };

  const onPointerDown = (e: ReactPointerEvent<HTMLCanvasElement>) => {
    if (e.pointerType === 'mouse' && e.button !== 0) return;
    drag.current = {
      id: e.pointerId,
      x0: e.clientX,
      y0: e.clientY,
      lastX: e.clientX,
      lastY: e.clientY,
      moved: false,
      samples: [{ t: performance.now(), x: e.clientX, y: e.clientY }],
    };
  };

  const onPointerMove = (e: ReactPointerEvent<HTMLCanvasElement>) => {
    const d = drag.current;
    const s = live.current;
    if (!d || d.id !== e.pointerId) return;
    if (!d.moved) {
      if (Math.hypot(e.clientX - d.x0, e.clientY - d.y0) < TAP_SLOP) return;
      d.moved = true;
      d.lastX = e.clientX;
      d.lastY = e.clientY;
      e.currentTarget.setPointerCapture(e.pointerId);
      beginPan();
    }
    const dx = e.clientX - d.lastX;
    const dy = e.clientY - d.lastY;
    d.lastX = e.clientX;
    d.lastY = e.clientY;
    s.panBase -= dx / s.scale;
    s.panYBase = clampY(s, s.panYBase + dy / s.scale);
    const now = performance.now();
    d.samples.push({ t: now, x: e.clientX, y: e.clientY });
    while (d.samples.length > 2 && now - d.samples[0]!.t > 100) d.samples.shift();
    s.kick(0.05);
  };

  const endPointer = (e: ReactPointerEvent<HTMLCanvasElement>, cancelled: boolean) => {
    const d = drag.current;
    const s = live.current;
    if (!d || d.id !== e.pointerId) return;
    drag.current = null;
    if (d.moved) {
      // The fling carries on at the speed the finger left with and slows with the same decay as the apps.
      const first = d.samples[0]!;
      const last = d.samples[d.samples.length - 1]!;
      const span = (last.t - first.t) / 1000;
      const still = cancelled || span < 0.016 || performance.now() - last.t > 80;
      const v = still ? 0 : (last.x - first.x) / span;
      const vy = still ? 0 : (last.y - first.y) / span;
      // Sideways and up or down alike.
      s.flingSpeed = -Math.max(-6000, Math.min(6000, v)) / s.scale;
      s.flingSpeedY = Math.max(-6000, Math.min(6000, vy)) / s.scale;
      s.flingAt = performance.now();
      s.kick(FLING_TAU * 6);
      return;
    }
    if (cancelled) return;
    // A tap: the label (with its dot) under the finger, the last drawn on top.
    const box = e.currentTarget.getBoundingClientRect();
    const x = e.clientX - box.left;
    const y = e.clientY - box.top;
    for (let i = s.hits.length - 1; i >= 0; i--) {
      const hit = s.hits[i]!;
      if (contains(hit.rect, x, y)) {
        choose(hit.spot);
        return;
      }
    }
  };

  // A trackpad's scroll moves the map too: sideways round the world, up and down as far as it goes.
  const onWheel = (e: ReactWheelEvent<HTMLCanvasElement>) => {
    const s = live.current;
    beginPan();
    s.panBase += e.deltaX / s.scale;
    s.panYBase = clampY(s, s.panYBase - e.deltaY / s.scale);
    s.kick(0.05);
  };

  /* ---- The panel ---- */

  const spot = plan ? (plan.spots[chosen] ?? plan.spots[0]!) : null;
  const round = plan ? plan.km / 40075 : 0;
  const area = plan ? (plan.everywhere ? 1 : (1 - Math.cos(plan.theta)) / 2) : 0;
  const locale = intlLocale();

  return (
    <div className={`reach ${closing ? 'closing' : ''}`} ref={rootRef} role="dialog" aria-modal="true" aria-label={t('trip.reach.map', { km: input.current.km.toLocaleString(locale) })}>
      <canvas
        ref={canvasRef}
        className="reach-canvas"
        role="img"
        aria-label={t('trip.reach.map', { km: input.current.km.toLocaleString(locale) })}
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={(e) => endPointer(e, false)}
        onPointerCancel={(e) => endPointer(e, true)}
        onWheel={onWheel}
      />
      <div className="reach-safe" ref={safeRef} aria-hidden="true" />
      <button type="button" className="reach-back" aria-label={t('trip.reach.back')} onClick={goBack}>
        <Icon name="arrow-left" size={22} />
      </button>
      {plan && (
        <div className="reach-sr">
          {plan.spots.map((sp, i) => (
            <button type="button" key={`${sp.name}-${i}`} aria-pressed={i === chosen} onClick={() => choose(i)}>
              {t('trip.reach.choose', { place: sp.name })}
            </button>
          ))}
        </div>
      )}
      {plan && spot && (
        <div className="reach-sheet" ref={sheetRef}>
          <span className="reach-grip" aria-hidden="true" />
          <div className="reach-head">
            <h2 className="reach-title">{plan.fromHome
                ? t('trip.reach.titleHome', { km: plan.km.toLocaleString(locale) })
                : t('trip.reach.title', { km: plan.km.toLocaleString(locale) })}</h2>
            {plan.startName && <p className="reach-from">{t('trip.reach.from', { city: plan.startName })}</p>}
          </div>
          <div className="reach-end" aria-live="polite">
            {spot.code && <Flag key={spot.code} code={spot.code} size={33} />}
            <div className="reach-end-text">
              <strong>{spot.name}</strong>
              {spot.sub && <span>{spot.sub}</span>}
            </div>
          </div>
          <div className="reach-facts">
            {round >= 1 ? (
              <div className="reach-fact">
                <strong>{`${round.toLocaleString(locale, { minimumFractionDigits: 1, maximumFractionDigits: 1 })}×`}</strong>
                <span>{t('trip.reach.around')}</span>
              </div>
            ) : (
              <div className="reach-fact">
                <strong>{reachPercent(round, locale)}</strong>
                <span>{t('trip.reach.circumference')}</span>
              </div>
            )}
            <div className="reach-fact">
              <strong>{reachPercent(area, locale)}</strong>
              <span>{t('trip.reach.surface')}</span>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

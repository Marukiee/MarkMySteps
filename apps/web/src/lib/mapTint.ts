/**
 * The base map in the colour of the trip's cover (Mark): a yellow cover gives a
 * warmer map, a blue one a cooler one. Only the ground is touched (land, water,
 * roads, borders), a little; the trip's own layers and every label keep their
 * colours, so the route, the dots and the text read exactly as before.
 */

export type Rgba = [number, number, number, number];

const clamp = (v: number, lo = 0, hi = 1) => Math.min(hi, Math.max(lo, v));

function hslToRgb(h: number, s: number, l: number): [number, number, number] {
  const c = (1 - Math.abs(2 * l - 1)) * s;
  const x = c * (1 - Math.abs(((h / 60) % 2) - 1));
  const m = l - c / 2;
  const [r, g, b] =
    h < 60 ? [c, x, 0] : h < 120 ? [x, c, 0] : h < 180 ? [0, c, x] : h < 240 ? [0, x, c] : h < 300 ? [x, 0, c] : [c, 0, x];
  return [(r + m) * 255, (g + m) * 255, (b + m) * 255];
}

/** A colour as written in a map style (#rgb, #rrggbb, rgb(), rgba(), hsl(), hsla()), or null. */
export function parseColor(value: string): Rgba | null {
  const v = value.trim().toLowerCase();
  const hex = /^#([0-9a-f]{3}|[0-9a-f]{6}|[0-9a-f]{8})$/.exec(v);
  if (hex) {
    const h = hex[1]!;
    const full = h.length === 3 ? h.split('').map((c) => c + c).join('') : h;
    const n = (i: number) => parseInt(full.slice(i, i + 2), 16);
    return [n(0), n(2), n(4), full.length === 8 ? n(6) / 255 : 1];
  }
  const fn = /^(rgba?|hsla?)\(([^)]+)\)$/.exec(v);
  if (!fn) return null;
  const parts = fn[2]!.split(/[\s,/]+/).filter(Boolean);
  if (parts.length < 3) return null;
  const num = (p: string) => parseFloat(p);
  const alpha = parts[3] !== undefined ? (parts[3].endsWith('%') ? num(parts[3]) / 100 : num(parts[3])) : 1;
  if (fn[1]!.startsWith('rgb')) {
    const ch = (p: string) => (p.endsWith('%') ? (num(p) / 100) * 255 : num(p));
    return [ch(parts[0]!), ch(parts[1]!), ch(parts[2]!), alpha];
  }
  const [r, g, b] = hslToRgb(((num(parts[0]!) % 360) + 360) % 360, clamp(num(parts[1]!) / 100), clamp(num(parts[2]!) / 100));
  return [r, g, b, alpha];
}

export function formatColor([r, g, b, a]: Rgba): string {
  return `rgba(${Math.round(r)},${Math.round(g)},${Math.round(b)},${Math.round(a * 1000) / 1000})`;
}

/** `color` moved `amount` of the way to `target`, its own transparency kept. */
export function mixColor(color: Rgba, target: Rgba, amount: number): Rgba {
  return [
    color[0] + (target[0] - color[0]) * amount,
    color[1] + (target[1] - color[1]) * amount,
    color[2] + (target[2] - color[2]) * amount,
    color[3],
  ];
}

/**
 * A paint value with every colour in it mixed towards `target`: a plain colour,
 * or one inside a zoom ramp or a match expression. Anything that is not a colour
 * (operators, numbers, field names) stays as it is.
 */
export function tintValue(value: unknown, target: Rgba, amount: number): unknown {
  if (typeof value === 'string') {
    const c = parseColor(value);
    return c ? formatColor(mixColor(c, target, amount)) : value;
  }
  if (Array.isArray(value)) return value.map((v) => tintValue(v, target, amount));
  // The older function form: { stops: [[zoom, colour], ...] }.
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, tintValue(v, target, amount)]));
  }
  return value;
}

/**
 * What the ground is mixed towards for a cover colour: the cover's hue, light on
 * a light map and deep on a dark one, so the map keeps its brightness and only
 * its temperature follows the photo. Null when there is no usable colour.
 */
export function groundTarget(cover: string | null | undefined, dark: boolean): Rgba | null {
  const c = cover ? parseColor(cover) : null;
  if (!c) return null;
  const [r, g, b] = [c[0] / 255, c[1] / 255, c[2] / 255];
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const l = (max + min) / 2;
  const d = max - min;
  if (d === 0) return null;
  const s = d / (1 - Math.abs(2 * l - 1));
  // A nearly grey cover says nothing about warm or cool.
  if (s < 0.12) return null;
  let h = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  h = (h * 60 + 360) % 360;
  const [tr, tg, tb] = dark ? hslToRgb(h, clamp(s, 0.35, 0.6), 0.2) : hslToRgb(h, clamp(s, 0.45, 0.75), 0.82);
  return [tr, tg, tb, 1];
}

/** The ground's paint properties: fills, lines and the background, never labels. */
export const GROUND_PAINT: Record<string, string[]> = {
  background: ['background-color'],
  fill: ['fill-color', 'fill-outline-color'],
  line: ['line-color'],
  'fill-extrusion': ['fill-extrusion-color'],
};

/** How far the ground moves towards the cover's colour: enough to feel, not to colour the map in. */
export const GROUND_AMOUNT = 0.16;

/** The part of a MapLibre map this needs, so it can be tested without one. */
export interface GroundMap {
  getStyle(): { layers?: { id: string; type: string; source?: unknown }[] } | undefined;
  getSource(id: string): { type: string } | undefined;
  getPaintProperty(layer: string, prop: string): unknown;
  setPaintProperty(layer: string, prop: string, value: unknown): unknown;
}

/** Per map: each ground colour as the style wrote it, and what this last put there. */
const memory = new WeakMap<object, Map<string, { original: unknown; applied: string }>>();

/**
 * Mixes the base map's ground towards the cover's colour, or puts it back when
 * there is none. The trip's own layers (routes, stops, all from GeoJSON) and
 * every label are left alone. Safe to call again at any time: a colour that no
 * longer matches what this put there came from a new style, and becomes the
 * new original.
 */
export function tintGround(map: GroundMap, cover: string | null | undefined, dark: boolean): void {
  let style: ReturnType<GroundMap['getStyle']>;
  try {
    style = map.getStyle();
  } catch {
    return; // not loaded yet: the style's own load calls this again
  }
  if (!style?.layers) return;
  const seen = memory.get(map) ?? new Map<string, { original: unknown; applied: string }>();
  memory.set(map, seen);
  const target = groundTarget(cover, dark);
  for (const layer of style.layers) {
    const props = GROUND_PAINT[layer.type];
    if (!props) continue;
    if (typeof layer.source === 'string' && map.getSource(layer.source)?.type === 'geojson') continue;
    for (const prop of props) {
      const key = `${layer.id}\u0000${prop}`;
      const now = map.getPaintProperty(layer.id, prop);
      let entry = seen.get(key);
      if (!entry || JSON.stringify(now) !== entry.applied) {
        if (now === undefined) continue;
        entry = { original: now, applied: JSON.stringify(now) };
        seen.set(key, entry);
      }
      const next = target ? tintValue(entry.original, target, GROUND_AMOUNT) : entry.original;
      const json = JSON.stringify(next);
      if (json === entry.applied) continue;
      map.setPaintProperty(layer.id, prop, next);
      entry.applied = json;
    }
  }
}

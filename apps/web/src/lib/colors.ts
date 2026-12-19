import { intlLocale, t } from '../i18n';

/** Stable per-traveller route colors — warm, distinct, readable on light maps. */
// The same twelve hues and the same hash as the apps (personColor), so a person has one colour everywhere.
const PALETTE = [
  '#e8613c', '#5b8def', '#2bb6a8', '#d9a441', '#7a5bd6', '#e34b8a',
  '#4caf50', '#3fa7d6', '#b5651d', '#9c27b0', '#00897b', '#c0392b',
];

export function colorForUser(userId: string): string {
  let hash = 0;
  for (const char of userId) {
    hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  }
  return PALETTE[hash % PALETTE.length]!;
}

/**
 * A trip's colour made readable on the map, as the apps do it (legibleColor): saturated enough, never so pale it
 * disappears on a light map or so dark it does on a dark one.
 */
export function legibleColor(hex: string, dark: boolean): string {
  const m = /^#?([0-9a-f]{6})$/i.exec(hex.trim());
  if (!m) return hex;
  const n = parseInt(m[1]!, 16);
  const r = ((n >> 16) & 255) / 255;
  const g = ((n >> 8) & 255) / 255;
  const b = (n & 255) / 255;
  const mx = Math.max(r, g, b);
  const mn = Math.min(r, g, b);
  const l = (mx + mn) / 2;
  const d = mx - mn;
  let h = 0;
  let sat = 0;
  if (d !== 0) {
    sat = d / (1 - Math.abs(2 * l - 1));
    h = mx === r ? ((g - b) / d) % 6 : mx === g ? (b - r) / d + 2 : (r - g) / d + 4;
    h *= 60;
    if (h < 0) h += 360;
  }
  const s2 = Math.min(96, Math.max(sat * 100, 48));
  const l2 = dark ? Math.min(80, Math.max(l * 100, 50)) : Math.max(26, Math.min(l * 100, 54));
  return `hsl(${h.toFixed(1)} ${s2.toFixed(1)}% ${l2.toFixed(1)}%)`;
}

/**
 * The colour of each traveller's line and photos, as in the apps (routeColor): the trip's own colour for the
 * organiser (or whoever recorded the line when they did not), every companion their own.
 */
export function routeColors(tripColor: string | null | undefined, primary: string | null, dark: boolean): (userId: string) => string {
  return (userId) => (tripColor && userId === primary ? legibleColor(tripColor, dark) : colorForUser(userId));
}

/** Mixes a #rrggbb colour toward white by `amount` (0..1). */
export function lighten(hex: string, amount: number): string {
  const m = /^#?([0-9a-f]{6})$/i.exec(hex.trim());
  if (!m) return hex;
  const n = parseInt(m[1]!, 16);
  const mix = (c: number) => Math.round(c + (255 - c) * amount);
  const r = mix((n >> 16) & 255);
  const g = mix((n >> 8) & 255);
  const b = mix(n & 255);
  return `#${((1 << 24) | (r << 16) | (g << 8) | b).toString(16).slice(1)}`;
}

/**
 * A trip date is a calendar day ("2026-06-15", or midnight UTC from a DATE
 * column), not a moment. Read in the device's own zone it came out a day early
 * west of Greenwich, so those are formatted in UTC; a real time keeps the
 * device's zone.
 */
function calendarZone(iso: string): 'UTC' | undefined {
  return /^\d{4}-\d{2}-\d{2}(T00:00(:00(\.000)?)?Z)?$/.test(iso) ? 'UTC' : undefined;
}

export function formatDate(iso: string): string {
  return new Date(iso).toLocaleDateString(intlLocale(), {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    timeZone: calendarZone(iso),
  });
}

/** A trip's two dates in full ("6 feb 2026 t/m 9 feb 2026"); one date when it is one day, never "6 t/m 6". */
export function formatDates(from: string, to: string): string {
  const a = formatDate(from);
  const b = formatDate(to);
  return a === b ? a : t('common.dateRange', { from: a, to: b });
}

/** Day and month only ("3 apr"), for a day inside a trip whose year the page already shows. */
export function formatDayMonth(iso: string): string {
  return new Date(iso).toLocaleDateString(intlLocale(), {
    day: 'numeric',
    month: 'short',
    timeZone: calendarZone(iso),
  });
}

/**
 * Compact stay range: "20 t/m 29 jul 2026", "20 jul t/m 3 aug 2026". Repeating
 * the month and year on both ends made the line too long to keep the weather
 * beside it, which is the only reason this exists. Without the year
 * ("20 t/m 29 jul") for a stop in a trip, as the apps show it; a range that
 * crosses New Year keeps both years.
 */
export function formatDateRange(from: string, to: string, withYear = true): string {
  const a = new Date(from);
  const b = new Date(to);
  const timeZone = calendarZone(from) && calendarZone(to);
  const utc = timeZone === 'UTC';
  const day = (d: Date) => d.toLocaleDateString(intlLocale(), { day: 'numeric', timeZone });
  const dayMonth = (d: Date) =>
    d.toLocaleDateString(intlLocale(), { day: 'numeric', month: 'short', timeZone });
  const full = (d: Date) =>
    d.toLocaleDateString(intlLocale(), { day: 'numeric', month: 'short', year: 'numeric', timeZone });
  const year = (d: Date) => (utc ? d.getUTCFullYear() : d.getFullYear());
  const month = (d: Date) => (utc ? d.getUTCMonth() : d.getMonth());
  const dayOf = (d: Date) => (utc ? d.getUTCDate() : d.getDate());
  // One day: just the date, no "t/m".
  if (year(a) === year(b) && month(a) === month(b) && dayOf(a) === dayOf(b)) {
    return withYear ? full(a) : dayMonth(a);
  }
  if (year(a) !== year(b)) return t('common.dateRange', { from: full(a), to: full(b) });
  const last = withYear ? full(b) : dayMonth(b);
  if (month(a) === month(b)) return t('common.dateRange', { from: day(a), to: last });
  return t('common.dateRange', { from: dayMonth(a), to: last });
}

export function formatDay(iso: string): string {
  return new Date(iso).toLocaleDateString(intlLocale(), {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    timeZone: calendarZone(iso),
  });
}

/**
 * A day ('YYYY-MM-DD', see photoDay) as text. Read at noon on this device's own
 * clock, so it says the same day in any time zone: a bare date would be read
 * as midnight UTC and come out a day early west of Greenwich.
 */
export function formatPhotoDay(day: string): string {
  return formatDay(`${day.slice(0, 10)}T12:00:00`);
}

/** "NL" → 🇳🇱 (regional indicator pair); empty for unknown codes. */
export function flagEmoji(countryCode?: string | null): string {
  if (!countryCode || countryCode.length !== 2) return '';
  const base = 0x1f1e6 - 65;
  const code = countryCode.toUpperCase();
  return String.fromCodePoint(base + code.charCodeAt(0), base + code.charCodeAt(1));
}

/** Deterministic warm gradient per trip — what a trip looks like before it has
 *  a photo on it. */
export function coverGradient(id: string): string {
  let hash = 0;
  for (const char of id) hash = (hash * 33 + char.charCodeAt(0)) >>> 0;
  const hue1 = hash % 360;
  const hue2 = (hue1 + 40) % 360;
  return `linear-gradient(135deg, hsl(${hue1} 45% 72%), hsl(${hue2} 50% 58%))`;
}

/**
 * Backdrop for a trip that has no photo yet: its own colour as a soft duotone,
 * else the gradient above. Shared by the cards on the home page and the header
 * on the trip itself, so a trip looks like the same trip in both places — the
 * header used to fall back to a blank panel.
 */
export function tripCoverBg(trip: { id: string; color?: string | null }): string {
  if (trip.color) return `linear-gradient(145deg, ${trip.color}, ${trip.color}b0)`;
  return coverGradient(trip.id);
}

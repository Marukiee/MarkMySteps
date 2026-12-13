/**
 * A trip's distance is what was travelled on the ground, flights left out, as
 * the server counts it (apps/api/src/trips/ground-km.ts; the same numbers).
 *
 * A flight leaves a jump in the recorded line: the last fix before take-off and
 * the first after landing. A long step from one fix to the next was flown when
 * it starts and ends where a planned flight does, when it went faster than any
 * car or train covers that distance, or when it is longer than any ground hop.
 * A step under HOP_KM always counts, so a fast train stays on the ground.
 */

/** Steps shorter than this are always ground. */
export const HOP_KM = 100;
/** Faster than this over a long step, it was flown. */
export const FAST_KMH = 250;
/** No ground step is this long without a fix. */
export const GAP_KM = 660;
/** A step whose ends lie this close to a planned flight's was that flight. */
export const MATCH_KM = 120;

/** Great-circle kilometres between two [lng, lat] points (as arc.ts, which needs the page to load). */
function haversineKm(a: [number, number], b: [number, number]): number {
  const r = Math.PI / 180;
  const h =
    Math.sin(((b[1] - a[1]) * r) / 2) ** 2 +
    Math.cos(a[1] * r) * Math.cos(b[1] * r) * Math.sin(((b[0] - a[0]) * r) / 2) ** 2;
  return 6371 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
}

/** A recorded fix: when (ms) and where ([lng, lat]). */
export interface Fix {
  at: number;
  c: [number, number];
}

/** Was the step from [a] to [b], [seconds] long, flown? [flights] are the plan's, [lng, lat] from and to. */
export function isFlown(
  a: [number, number],
  b: [number, number],
  seconds: number,
  flights: [number, number][][],
): boolean {
  const km = haversineKm(a, b);
  if (km <= HOP_KM) return false;
  if (km > GAP_KM) return true;
  if (seconds <= 0 || (km / seconds) * 3600 > FAST_KMH) return true;
  return flights.some((f) => {
    const start = f[0];
    const end = f[f.length - 1];
    if (!start || !end) return false;
    return (
      (haversineKm(start, a) < MATCH_KM && haversineKm(end, b) < MATCH_KM) ||
      (haversineKm(start, b) < MATCH_KM && haversineKm(end, a) < MATCH_KM)
    );
  });
}

/** Kilometres on the ground along [fixes], in time order. */
export function groundKm(fixes: Fix[], flights: [number, number][][]): number {
  let km = 0;
  for (let i = 1; i < fixes.length; i++) {
    const a = fixes[i - 1]!;
    const b = fixes[i]!;
    if (isFlown(a.c, b.c, (b.at - a.at) / 1000, flights)) continue;
    km += haversineKm(a.c, b.c);
  }
  return km;
}

import { Prisma } from '@prisma/client';
import { notFlown } from './flown-fixes';
import { kmLngLat } from './trip-schedule';

/**
 * A trip's distance is what was travelled on the ground: driven, walked, by
 * train, bus or boat. A flight is not (Mark: on IJsland rondom you want the
 * length of the road trip, not the two flights that got you there).
 *
 * A flight leaves a jump in the recorded line: the last fix before take-off and
 * the first after landing, hundreds of kilometres apart. Summed as a straight
 * line, it made a weekend in Lisbon thousands of kilometres long. So each step
 * from one fix to the next is checked, and a jump that was flown is left out:
 *
 * - it starts and ends where a planned flight does (the plan knows its airports);
 * - or it went faster than any car or train covers that distance;
 * - or it is longer than the globe lets a ground hop be (FLIGHT_GAP_KM in
 *   trips.service): no fix for 660 km is no road anyone drove.
 *
 * Only a long step can be a flight: below HOP_KM it is always counted, so a fast
 * train between two fixes stays on the ground.
 */

/** Steps shorter than this are always ground. */
export const HOP_KM = 100;
/** Faster than this over a long step, it was flown: no car or train averages it. */
export const FAST_KMH = 250;
/** No ground step is this long without a fix (as the globe's FLIGHT_GAP_KM). */
export const GAP_KM = 660;
/** A step whose ends lie this close to a planned flight's airports was that flight. */
export const MATCH_KM = 120;

/** One long step of a recorded line: its metres, its seconds, and where it started and ended. */
export type Hop = [meters: number, seconds: number, fromLng: number, fromLat: number, toLng: number, toLat: number];

/** One traveller's recorded line: how long it is all told, and its long steps. */
export interface TrackedLine {
  meters: number;
  hops: Hop[];
}

/** Was this step flown, given where the plan's flights took off and landed? */
export function isFlown(hop: Hop, flights: [number, number][][]): boolean {
  const [meters, seconds, aLng, aLat, bLng, bLat] = hop;
  const km = meters / 1000;
  if (km <= HOP_KM) return false;
  if (km > GAP_KM) return true;
  if (seconds <= 0 || (km / seconds) * 3600 > FAST_KMH) return true;
  const a: [number, number] = [aLng, aLat];
  const b: [number, number] = [bLng, bLat];
  return flights.some((f) => {
    const start = f[0];
    const end = f[f.length - 1];
    if (!start || !end) return false;
    // Either way round: the flight out or the flight home.
    return (
      (kmLngLat(start, a) < MATCH_KM && kmLngLat(end, b) < MATCH_KM) ||
      (kmLngLat(start, b) < MATCH_KM && kmLngLat(end, a) < MATCH_KM)
    );
  });
}

/** One traveller's kilometres on the ground. */
export function groundKm(line: TrackedLine, flights: [number, number][][]): number {
  const flown = line.hops.filter((h) => isFlown(h, flights)).reduce((sum, h) => sum + h[0], 0);
  return Math.max(0, line.meters - flown) / 1000;
}

/**
 * The trip's kilometres on the ground, as one traveller covered them: the one who
 * covered the most. Everyone's points in one line zigzag between phones whose
 * tracks do not line up and count the stretch double (Mark).
 */
export function travellerKm(lines: TrackedLine[], flights: [number, number][][]): number {
  return lines.reduce((best, line) => Math.max(best, groundKm(line, flights)), 0);
}

/** A row of [trackedLinesSql]: one traveller on one trip. */
export interface TrackedLineRow {
  tripId: string;
  userId: string;
  meters: number | null;
  hops: Hop[] | string | null;
}

/** A row as a [TrackedLine]: the driver may hand json over as text. */
export function trackedLine(row: TrackedLineRow): TrackedLine {
  const raw = typeof row.hops === 'string' ? (JSON.parse(row.hops) as Hop[]) : row.hops ?? [];
  return { meters: Number(row.meters ?? 0), hops: raw.map((h) => h.map(Number) as Hop) };
}

/**
 * Every traveller's recorded line on the trips [where] picks, one row each, with
 * its long steps (see [isFlown]). The steps run fix to fix in time order, as the
 * line ST_MakeLine draws, so the sum is that line's length. [flown] are the points
 * made in the air (flown-fixes.ts), which that line leaves out.
 */
export function trackedLinesSql(where: Prisma.Sql, flown: string[] = []): Prisma.Sql {
  return Prisma.sql`
    SELECT "tripId", "userId",
           COALESCE(SUM(meters), 0) AS meters,
           COALESCE(
             json_agg(json_build_array(meters, seconds, ST_X(prev), ST_Y(prev), ST_X(geom), ST_Y(geom)))
               FILTER (WHERE meters > ${HOP_KM * 1000}),
             '[]'::json
           ) AS hops
    FROM (
      SELECT "tripId", "userId", geom, prev,
             ST_Distance(prev::geography, geom::geography) AS meters,
             EXTRACT(EPOCH FROM ("recordedAt" - "prevAt"))::float8 AS seconds
      FROM (
        SELECT "tripId", "userId", geom, "recordedAt",
               LAG(geom) OVER w AS prev,
               LAG("recordedAt") OVER w AS "prevAt"
        FROM location_points
        WHERE geom IS NOT NULL AND ${where} ${notFlown(flown)}
        WINDOW w AS (PARTITION BY "tripId", "userId" ORDER BY "recordedAt")
      ) fixes
      WHERE prev IS NOT NULL
    ) steps
    GROUP BY "tripId", "userId"
  `;
}

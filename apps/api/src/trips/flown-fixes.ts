import { PointSource, Prisma } from '@prisma/client';
import type { PrismaService } from '../prisma/prisma.service';
import { kmLngLat, PlanFlight, PlanStop, planTrip } from './trip-schedule';

/**
 * The fixes a phone made in the air.
 *
 * A planned flight is drawn as its own dotted bow, and the recorded line breaks
 * off where it left and picks up where it landed. One fix on the way, or one
 * photo out of the window that knows where it was taken, cut that jump in two:
 * a solid line from the airport to somewhere over the sea, and a second bow from
 * there (Mark). So whatever was recorded between take-off and landing of a
 * flight in the plan is left out of the line. It stays stored, and a photo keeps
 * its place on the map.
 *
 * Only the plan makes a flight. A recording without one is drawn as it is.
 *
 * Around a flight a phone sometimes hands over an old place once more: over
 * Germany, and for one fix back at the airport it left from. That put the
 * take-off there, and everything before it back in the line (Mark). Such a
 * stray is no place anybody was, so it is left out as well.
 */

export interface Fix {
  id: string;
  /** When, in milliseconds. */
  t: number;
  /** Where, [lng, lat]. */
  at: [number, number];
  /** Drawn by hand: somebody wants it there, so it always stays. */
  drawn?: boolean;
}

const HOUR = 3_600_000;
/** This close to an airport is at the airport. */
const GATE_KM = 25;
/** And this close is the city it belongs to: the last fix at home, the first one downtown. */
const NEAR_KM = 120;
/** Over the ground nobody keeps this up from one fix to the next. */
const FLYING_KMH = 200;
/** Nor this, as the crow flies, with the wait at the gate counted in. */
const AWAY_KMH = 150;

/** From one fix to the next nobody does this, not in a plane either... */
const STRAY_KMH = 1500;
/** ...and a wobble of the fix itself stays under this. */
const STRAY_KM = 100;
/** So many strays in a row at most: with more, nothing says which place is the old one. */
const STRAY_RUN = 5;

const speed = (a: Fix, b: Fix): number => {
  const hours = Math.abs(b.t - a.t) / HOUR;
  const km = kmLngLat(a.at, b.at);
  return hours > 0 ? km / hours : km > 0 ? Infinity : 0;
};

/** Fixes that leap away and right back, faster than anything goes: the ids of those in between. */
function strayFixes(list: Fix[]): Set<string> {
  const leap = (a: Fix, b: Fix): boolean => kmLngLat(a.at, b.at) > STRAY_KM && speed(a, b) > STRAY_KMH;
  const strays = new Set<string>();
  let last = list[0];
  for (let i = 1; i < list.length; i++) {
    const f = list[i]!;
    const back = !f.drawn && leap(last!, f) && list.slice(i + 1, i + 1 + STRAY_RUN).some((n) => leap(f, n) && !leap(last!, n));
    if (back) strays.add(f.id);
    else last = f;
  }
  return strays;
}

/**
 * One traveller's fixes, oldest first, against the plan's flights: the ids of
 * those made in the air, and of strays around a flight.
 */
export function flownFixes(fixes: Fix[], flights: PlanFlight[]): Set<string> {
  const flown = new Set<string>();
  for (const flight of flights) {
    const [from, to] = flight.path;
    const km = kmLngLat(from, to);
    const near = Math.min(NEAR_KM, km / 3);
    const gate = Math.min(GATE_KM, km / 6);
    // A day either side: the plan's day is a local one, and a night flight lands on the next.
    const day = Date.parse(`${flight.day}T00:00:00Z`);
    const around = fixes.filter((f) => f.t >= day - 24 * HOUR && f.t < day + 48 * HOUR);
    const strays = strayFixes(around);
    strays.forEach((id) => flown.add(id));
    const list = around.filter((f) => !strays.has(f.id));

    let left = -1;
    let landed = -1;
    for (let i = 0; i < list.length && landed < 0; i++) {
      if (kmLngLat(list[i]!.at, from) <= near) left = i;
      else if (left >= 0 && kmLngLat(list[i]!.at, to) <= near) landed = i;
    }
    if (left < 0) landed = list.findIndex((f) => kmLngLat(f.at, to) <= near);
    // Too long under way for one flight: nothing says these two belong together.
    const together = left >= 0 && landed >= 0 && list[landed]!.t - list[left]!.t <= (km / 400 + 12) * HOUR;

    // A fix just after take-off is still near the airport: the one at the gate is where the ground ends.
    if (left >= 0) {
      for (let i = left; i >= 0 && list[left]!.t - list[i]!.t <= 3 * HOUR; i--) {
        if (kmLngLat(list[i]!.at, from) <= gate) { left = i; break; }
      }
    }
    if (together) {
      for (let i = landed; i < list.length && list[i]!.t - list[landed]!.t <= HOUR; i++) {
        if (kmLngLat(list[i]!.at, to) <= gate) { landed = i; break; }
      }
      const between = list.slice(left, landed + 1);
      // Gone by road or rail after all: then it is a recording of that, not of a flight.
      const fast = between.some((f, i) => i > 0 && kmLngLat(between[i - 1]!.at, f.at) > gate && speed(between[i - 1]!, f) > FLYING_KMH);
      if (fast) between.slice(1, -1).forEach((f) => !f.drawn && flown.add(f.id));
      continue;
    }
    // Still in the air, or the phone only came back on far from the airport: away
    // from where it left for as long as it goes at a plane's pace the right way.
    const follow = (way: Fix[], start: [number, number], end: [number, number]): void => {
      const anchor = way[0]!;
      for (let i = 1; i < way.length; i++) {
        const f = way[i]!;
        const out = kmLngLat(start, f.at);
        const onCourse = out + kmLngLat(f.at, end) <= km * 1.1 + 50;
        const inTime = Math.abs(f.t - anchor.t) <= (km / 600 + 3) * HOUR;
        const atPace = speed(anchor, f) > AWAY_KMH || speed(way[i - 1]!, f) > FLYING_KMH;
        if (out <= gate || !onCourse || !inTime || !atPace) return;
        if (!f.drawn) flown.add(f.id);
      }
    };
    if (left >= 0) follow(list.slice(left), from, to);
    // Tracking that only started on board: the same, back from where it landed.
    else if (landed >= 0) follow(list.slice(0, landed + 1).reverse(), to, from);
  }
  return flown;
}

/** What [flownIds] needs to know of a trip. */
export interface PlannedTrip {
  id: string;
  startDate: Date;
  stops: PlanStop[];
}

/**
 * The ids of every recorded point and photo made in the air, on these trips.
 * Reads only the days around a planned flight, so a trip without one costs nothing.
 */
export async function flownIds(prisma: PrismaService, trips: PlannedTrip[]): Promise<string[]> {
  const flights = new Map<string, PlanFlight[]>();
  const when: { tripId: string; from: Date; to: Date }[] = [];
  for (const trip of trips) {
    const planned = planTrip(trip.stops, trip.startDate).flights;
    if (planned.length === 0) continue;
    flights.set(trip.id, planned);
    for (const f of planned) {
      const day = Date.parse(`${f.day}T00:00:00Z`);
      when.push({ tripId: trip.id, from: new Date(day - 24 * HOUR), to: new Date(day + 48 * HOUR) });
    }
  }
  if (when.length === 0) return [];

  const around = (column: Prisma.Sql) =>
    Prisma.join(
      when.map((w) => Prisma.sql`("tripId" = ${w.tripId}::uuid AND ${column} >= ${w.from} AND ${column} < ${w.to})`),
      ' OR ',
    );
  const rows = await prisma.$queryRaw<
    { id: string; tripId: string; userId: string; t: Date; lng: number; lat: number; source: string | null }[]
  >`
    SELECT id, "tripId", "userId", "recordedAt" AS t, ST_X(geom) AS lng, ST_Y(geom) AS lat, source::text AS source
    FROM location_points
    WHERE geom IS NOT NULL AND (${around(Prisma.sql`"recordedAt"`)})
    UNION ALL
    SELECT id, "tripId", "userId", "takenAt" AS t, ST_X(geom) AS lng, ST_Y(geom) AS lat, NULL AS source
    FROM media_refs
    WHERE geom IS NOT NULL AND (${around(Prisma.sql`"takenAt"`)})
    ORDER BY t
  `;
  const perTraveller = new Map<string, { tripId: string; fixes: Fix[] }>();
  for (const r of rows) {
    const key = `${r.tripId}/${r.userId}`;
    const one = perTraveller.get(key) ?? { tripId: r.tripId, fixes: [] };
    one.fixes.push({
      id: r.id,
      t: r.t.getTime(),
      at: [r.lng, r.lat],
      drawn: r.source === PointSource.MANUAL || r.source === PointSource.ROUTE_FILL,
    });
    perTraveller.set(key, one);
  }
  return [...perTraveller.values()].flatMap((one) => [...flownFixes(one.fixes, flights.get(one.tripId) ?? [])]);
}

/** Leaves the rows with these ids out of a query: an empty list leaves everything in. */
export const notFlown = (ids: string[]): Prisma.Sql => Prisma.sql`AND id <> ALL(${ids}::uuid[])`;

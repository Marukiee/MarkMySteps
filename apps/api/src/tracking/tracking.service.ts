import { BadRequestException, Injectable, NotFoundException } from '@nestjs/common';
import { randomUUID } from 'crypto';
import { LocationPoint, PointSource, Prisma } from '@prisma/client';
import { PrismaService } from '../prisma/prisma.service';
import { flownIds, notFlown } from '../trips/flown-fixes';
import { PLAN_STOP_SELECT } from '../trips/trip-schedule';
import { TripsService } from '../trips/trips.service';
import { ManualPointDto, TrackPointDto } from './dto/track-points.dto';
import { coded } from '../common/i18n';
import { MAX_UTC_OFFSET_MS } from '../media/photo-day';

export interface BatchResult {
  received: number;
  added: number;
}

export interface RouteFeature {
  type: 'Feature';
  geometry: unknown; // GeoJSON LineString
  properties: {
    userId: string;
    displayName: string;
    pointCount: number;
  };
}

export interface RouteCollection {
  type: 'FeatureCollection';
  features: RouteFeature[];
}

/** One raw stored fix, as shown in the day editor. */
export interface TrackedPoint {
  id: string;
  latitude: number;
  longitude: number;
  recordedAt: string;
  accuracy: number | null;
  source: PointSource;
}

export interface LiveFix {
  userId: string;
  displayName: string;
  hasAvatar: boolean;
  latitude: number;
  longitude: number;
  recordedAt: string;
  accuracy: number | null;
}

/** Simplification tolerance in degrees (~33 m at the equator) to smooth out indoor stay jitter. */
const DEFAULT_TOLERANCE = 0.0003;
const MAX_TOLERANCE = 0.01;

@Injectable()
export class TrackingService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly trips: TripsService,
  ) {}

  /**
   * Idempotent batch ingest: duplicates (same clientId) are skipped.
   *
   * Nothing may be added to a trip that is over. A queue held on a phone with
   * no signal still lands — those fixes were recorded while the trip ran — but
   * anything stamped after the last day is dropped, from the owner and from
   * fellow travellers alike. A finished trip is finished.
   */
  async ingestBatch(
    tripId: string,
    userId: string,
    points: TrackPointDto[],
  ): Promise<BatchResult> {
    await this.trips.assertCanTrack(tripId, userId);
    const window = await this.tripWindow(tripId);

    const inTrip = points.filter((p) => {
      const at = new Date(p.recordedAt).getTime();
      return Number.isFinite(at) && at >= window.from && at <= window.to;
    });
    if (inTrip.length === 0) return { received: points.length, added: 0 };

    const { count } = await this.prisma.locationPoint.createMany({
      data: inTrip.map((p) => ({
        tripId,
        userId,
        clientId: p.clientId,
        recordedAt: new Date(p.recordedAt),
        latitude: p.latitude,
        longitude: p.longitude,
        accuracy: p.accuracy,
        altitude: p.altitude,
        source: PointSource.TRACKED,
      })),
      skipDuplicates: true,
    });

    return { received: points.length, added: count };
  }

  /**
   * The days a trip's own points may fall on: its start, through the end of
   * its last day.
   */
  private async tripWindow(tripId: string): Promise<{ from: number; to: number }> {
    const trip = await this.prisma.trip.findUniqueOrThrow({
      where: { id: tripId },
      select: { startDate: true, endDate: true },
    });
    // Dates are DATE columns (midnight UTC), but a trip's days are the days where
    // the traveller is: the first day starts up to 14 hours before midnight UTC
    // (UTC+14) and the last one ends up to 12 hours after it (UTC-12). Cut at UTC
    // midnight, the evening of the last day on the US west coast was thrown away.
    return {
      from: trip.startDate.getTime() - MAX_UTC_OFFSET_MS,
      to: trip.endDate.getTime() + 86_400_000 + 12 * 60 * 60 * 1000,
    };
  }

  /** Manual/imported waypoints for shaping the route, oldest first. */
  async listManualPoints(
    tripId: string,
    userId: string,
  ): Promise<{ id: string; latitude: number; longitude: number; recordedAt: string }[]> {
    await this.trips.getForMember(tripId, userId);
    const points = await this.prisma.locationPoint.findMany({
      where: { tripId, source: PointSource.MANUAL },
      orderBy: { recordedAt: 'asc' },
      select: { id: true, latitude: true, longitude: true, recordedAt: true },
    });
    return points.map((p) => ({ ...p, recordedAt: p.recordedAt.toISOString() }));
  }

  /**
   * Every one of the caller's OWN points for one calendar day, raw and
   * unsimplified — this is the editing view, where you check whether the route
   * actually matches where you went and drag the odd fix into place.
   */
  async listDayPoints(tripId: string, userId: string, day: string): Promise<TrackedPoint[]> {
    await this.trips.getForMember(tripId, userId);
    const start = new Date(`${day}T00:00:00.000Z`);
    if (Number.isNaN(start.getTime())) {
      throw new BadRequestException('day must be YYYY-MM-DD');
    }
    const points = await this.prisma.locationPoint.findMany({
      where: {
        tripId,
        userId,
        recordedAt: { gte: start, lt: new Date(start.getTime() + 86_400_000) },
      },
      orderBy: { recordedAt: 'asc' },
      select: {
        id: true,
        latitude: true,
        longitude: true,
        recordedAt: true,
        accuracy: true,
        source: true,
      },
    });
    return points.map((p) => ({
      id: p.id,
      latitude: p.latitude,
      longitude: p.longitude,
      recordedAt: p.recordedAt.toISOString(),
      accuracy: p.accuracy,
      source: p.source,
    }));
  }

  /** Which days of the trip the caller has points for, newest first. */
  async listTrackedDays(tripId: string, userId: string): Promise<{ day: string; count: number }[]> {
    await this.trips.getForMember(tripId, userId);
    const rows = await this.prisma.$queryRaw<{ day: Date; count: bigint }[]>`
      SELECT date_trunc('day', "recordedAt") AS day, COUNT(*) AS count
      FROM location_points
      WHERE "tripId" = ${tripId}::uuid AND "userId" = ${userId}::uuid
      GROUP BY 1
      ORDER BY 1 DESC
    `;
    return rows.map((r) => ({ day: r.day.toISOString().slice(0, 10), count: Number(r.count) }));
  }

  /**
   * The trip's days that have anything on them, for everybody on it.
   *
   * The day picker offers what there is to see rather than every date between
   * the two ends of the trip: a day nobody tracked and nobody photographed
   * would filter the map down to nothing.
   */
  async listTripDays(
    tripId: string,
    userId: string,
  ): Promise<{ day: string; points: number; photos: number }[]> {
    await this.trips.getForMember(tripId, userId);
    const rows = await this.prisma.$queryRaw<{ day: Date; points: bigint; photos: bigint }[]>`
      SELECT
        date_trunc('day', t) AS day,
        SUM(CASE WHEN kind = 'point' THEN 1 ELSE 0 END) AS points,
        SUM(CASE WHEN kind = 'photo' THEN 1 ELSE 0 END) AS photos
      FROM (
        SELECT "recordedAt" AS t, 'point' AS kind
        FROM location_points WHERE "tripId" = ${tripId}::uuid
        UNION ALL
        SELECT "takenAt" AS t, 'photo' AS kind
        FROM media_refs WHERE "tripId" = ${tripId}::uuid
      ) x
      GROUP BY 1
      ORDER BY 1 ASC
    `;
    return rows.map((r) => ({
      day: r.day.toISOString().slice(0, 10),
      points: Number(r.points),
      photos: Number(r.photos),
    }));
  }

  /** Drag a point to where you actually were. Only your own points. */
  async movePoint(
    tripId: string,
    userId: string,
    pointId: string,
    latitude: number,
    longitude: number,
  ): Promise<void> {
    await this.trips.getForEditor(tripId, userId);
    const { count } = await this.prisma.locationPoint.updateMany({
      where: { id: pointId, tripId, userId },
      data: { latitude, longitude },
    });
    if (count === 0) throw new NotFoundException('Point not found');
  }

  /** Hand-placed point to complete a route where tracking has gaps. */
  async addManualPoint(
    tripId: string,
    userId: string,
    dto: ManualPointDto,
  ): Promise<LocationPoint> {
    await this.trips.getForEditor(tripId, userId);
    const window = await this.tripWindow(tripId);
    const at = dto.recordedAt ? new Date(dto.recordedAt).getTime() : Date.now();
    if (!Number.isFinite(at) || at < window.from || at > window.to) {
      throw new BadRequestException(coded('Dat moment valt buiten deze reis.', 'point.outsideTrip'));
    }
    return this.prisma.locationPoint.create({
      data: {
        tripId,
        userId,
        recordedAt: new Date(at),
        latitude: dto.latitude,
        longitude: dto.longitude,
        source: PointSource.MANUAL,
      },
    });
  }

  /** Users may only delete their own points. */
  async removePoint(tripId: string, userId: string, pointId: string): Promise<void> {
    await this.trips.getForEditor(tripId, userId);
    const { count } = await this.prisma.locationPoint.deleteMany({
      where: { id: pointId, tripId, userId },
    });
    if (count === 0) {
      throw new NotFoundException('Point not found');
    }
  }

  /**
   * Wipes the caller's own tracked/imported route data for a trip. Points put
   * on the map by hand stay, unless `includeManual` (the person chooses). With
   * `day` (YYYY-MM-DD) only that calendar day is cleared. The trip itself is
   * untouched.
   */
  async clearTracked(
    tripId: string,
    userId: string,
    day?: string,
    includeManual = false,
  ): Promise<{ deleted: number }> {
    await this.trips.getForEditor(tripId, userId);
    const where: Prisma.LocationPointWhereInput = {
      tripId,
      userId,
      source: {
        in: [
          PointSource.TRACKED,
          PointSource.IMPORTED,
          PointSource.ROUTE_FILL,
          ...(includeManual ? [PointSource.MANUAL] : []),
        ],
      },
    };
    if (day) {
      const start = new Date(`${day}T00:00:00.000Z`);
      if (Number.isNaN(start.getTime())) {
        throw new NotFoundException('Invalid day');
      }
      where.recordedAt = { gte: start, lt: new Date(start.getTime() + 86_400_000) };
    }
    const { count } = await this.prisma.locationPoint.deleteMany({ where });
    return { deleted: count };
  }

  /**
   * Per-traveller simplified routes as GeoJSON.
   *
   * Point sources are merged on the server: recorded GPS fixes plus photo
   * EXIF locations (media_refs) — so a route appears even when someone
   * never ran the tracker, and photo spots fill tracking gaps. The merged
   * sequence is ordered by time, built into a line with ST_MakeLine and
   * reduced with ST_SimplifyPreserveTopology so the client never receives
   * thousands of raw points.
   */
  async getRoutes(
    tripId: string,
    requesterId: string,
    options: { userIds?: string[]; tolerance?: number; includePhotos?: boolean; day?: string } = {},
  ): Promise<RouteCollection> {
    await this.trips.getForMember(tripId, requesterId);
    return this.getRoutesUnchecked(tripId, options);
  }

  /** No membership check — caller must have authorized access (share links). */
  /**
   * "Snap to roads": near a straight gap in the caller's own line, route the two
   * bracketing points over real roads (keyless OSM) and store the road polyline
   * as MANUAL points so the ugly straight stretch becomes a proper route.
   */
  async fillRoute(
    tripId: string,
    userId: string,
    lng: number,
    lat: number,
  ): Promise<{ added: number }> {
    await this.trips.getForEditor(tripId, userId);
    const merged = await this.anchors(tripId, userId);
    const cut = nearestGap(merged, lng, lat);
    const gap = { a: merged[cut - 1]!, b: merged[cut]!, inner: [] as Anchor[] };

    const road = await osrmRoute([gap.a.lng, gap.a.lat], [gap.b.lng, gap.b.lat]);
    if (road.length < 3) {
      throw new BadRequestException(coded('Kon geen route over de weg vinden.', 'route.noRoad'));
    }

    // Keep only the intermediate vertices, and cap them so a long motorway
    // route never inserts thousands of points (which would choke the map).
    return this.storeFill(tripId, userId, gap, downsample(road.slice(1, -1), 120));
  }

  /**
   * The same gesture, over rails.
   *
   * A train is where the tracker gives up: a tunnel under the Pyrenees, a
   * steel carriage at three hundred an hour, and the line comes back an hour
   * later half a country away. The road router is no use — it would send the
   * route down the motorway alongside — so the two stations are asked for by
   * hand and the stretch between them is routed over real track.
   *
   * The stations are drawn into the line themselves, so the result runs from
   * the last fix before the train straight to the platform, along the rails,
   * and out of the far station to wherever the tracker picked up again. One
   * connected line, not a rail line floating loose beside the journey.
   */
  async fillTrainRoute(
    tripId: string,
    userId: string,
    lng: number,
    lat: number,
    from: { lng: number; lat: number },
    to: { lng: number; lat: number },
  ): Promise<{ added: number }> {
    await this.trips.getForEditor(tripId, userId);
    const merged = await this.anchors(tripId, userId);
    const cut = nearestGap(merged, lng, lat);

    // Which station the journey left from follows from the gap, not from which
    // box they were typed into: entering them the other way round would
    // otherwise cross the line over itself.
    const a = merged[cut - 1]!;
    const b = merged[cut]!;
    const straight = segLenKm(a, from) + segLenKm(b, to) <= segLenKm(a, to) + segLenKm(b, from);
    const dep = straight ? from : to;
    const arr = straight ? to : from;
    const gap = stationSpan(merged, cut, dep, arr);

    const rails = await railRoute([dep.lng, dep.lat], [arr.lng, arr.lat]);
    if (rails.length < 3) {
      throw new BadRequestException(
        coded(
          'Kon geen spoorroute tussen die stations vinden. Buiten Europa kent de spoorkaart geen route.',
          'route.noRail',
        ),
      );
    }

    // The stations themselves bracket the rails, so the line joins the track
    // either side of the gap instead of starting at whatever bit of rail the
    // router snapped to.
    const line: [number, number][] = [
      [dep.lng, dep.lat],
      ...downsample(rails, 150),
      [arr.lng, arr.lat],
    ];
    // Whatever the tracker caught mid-ride goes.
    //
    // It used to be kept and used to time the drawn line, on the grounds that
    // it is real. But one fix out of a tunnel is nowhere near the track the
    // router draws, and a line ordered by time then runs out to it and back: a
    // spike across half a province, which is the thing this gesture exists to
    // get rid of. The rails are the better answer for that stretch, so the
    // stretch is theirs. Photos are never touched — a picture out of the window
    // is a place somebody stood, and the drawn line is timed to pass it.
    if (gap.inner.some((p) => p.kind === 'fix')) {
      await this.prisma.locationPoint.deleteMany({
        where: { tripId, userId, recordedAt: { gt: gap.a.t, lt: gap.b.t } },
      });
    }
    return this.storeFill(tripId, userId, gap, line);
  }

  /**
   * Everything of this traveller's that sits on the timeline, in order.
   *
   * The fixes and the geotagged photos are what actually happened; the planned
   * stops are there so a trip nobody tracked still has two ends to draw
   * between. Which is which matters later — a planned stop is a date, not a
   * moment, and it must not be trusted to say when a train passed a place.
   */
  private async anchors(tripId: string, userId: string): Promise<Anchor[]> {
    const rows = await this.prisma.$queryRaw<
      { t: Date; lat: number; lng: number; kind: 'fix' | 'photo' }[]
    >`
      SELECT t, kind, ST_Y(geom::geometry) AS lat, ST_X(geom::geometry) AS lng
      FROM (
        SELECT "recordedAt" AS t, geom, 'fix' AS kind FROM location_points
        WHERE "tripId" = ${tripId}::uuid AND "userId" = ${userId}::uuid
        UNION ALL
        SELECT "takenAt" AS t, geom, 'photo' AS kind FROM media_refs
        WHERE "tripId" = ${tripId}::uuid AND "userId" = ${userId}::uuid AND geom IS NOT NULL
      ) x
      ORDER BY t
    `;

    // The planned stops count as anchors too. A straight line between two
    // stops that were never tracked is exactly the stretch somebody wants to
    // fill in, and without this the gesture answered "there is no route yet"
    // on precisely the trips that needed it. Their times come from the trip
    // start plus the nights before them — the same arithmetic the planner
    // shows — so they slot into the sequence where they belong.
    const planned = await this.plannedAnchors(tripId);
    const merged: Anchor[] = [
      ...rows,
      ...planned.map((p) => ({ ...p, kind: 'plan' as const })),
    ].sort((a, b) => a.t.getTime() - b.t.getTime());
    if (merged.length < 2) {
      throw new BadRequestException(coded('Er is nog geen route om aan te vullen.', 'route.nothingToFill'));
    }
    return merged;
  }

  /** Stores a drawn line as the stretch between two anchors, spread over the
   *  time the journey took. */
  private async storeFill(
    tripId: string,
    userId: string,
    gap: { a: Anchor; b: Anchor; inner: Anchor[] },
    line: [number, number][],
  ): Promise<{ added: number }> {
    const times = spreadTimes(line, gap);
    const data = line.map((c, i) => ({
      tripId,
      userId,
      clientId: randomUUID(),
      recordedAt: new Date(times[i]!),
      latitude: c[1],
      longitude: c[0],
      // Its own source so it can be removed separately, without touching real
      // tracked GPS, and it's not drawn as editable waypoint dots.
      source: PointSource.ROUTE_FILL,
    }));
    await this.prisma.locationPoint.createMany({ data, skipDuplicates: true });
    return { added: data.length };
  }

  /**
   * The trip's planned stops as timed points.
   *
   * Dates are never stored on a stop — they follow from the trip's start plus
   * the nights of everything before it — so they are worked out here. Day
   * trips are excursions, not legs, and are left out.
   */
  private async plannedAnchors(
    tripId: string,
  ): Promise<{ t: Date; lat: number; lng: number }[]> {
    const trip = await this.prisma.trip.findUnique({
      where: { id: tripId },
      select: {
        startDate: true,
        stops: {
          where: { parentStopId: null },
          orderBy: { orderIndex: 'asc' },
          select: { latitude: true, longitude: true, nights: true },
        },
      },
    });
    if (!trip) return [];
    const out: { t: Date; lat: number; lng: number }[] = [];
    let cursor = trip.startDate.getTime();
    for (const stop of trip.stops) {
      if (stop.latitude != null && stop.longitude != null) {
        out.push({ t: new Date(cursor), lat: stop.latitude, lng: stop.longitude });
      }
      cursor += stop.nights * 86_400_000;
    }
    return out;
  }

  /** Is there an auto-drawn stretch near this point? */
  async hasRouteFillNear(
    tripId: string,
    userId: string,
    lng: number,
    lat: number,
  ): Promise<{ near: boolean }> {
    await this.trips.getForMember(tripId, userId);
    const points = await this.prisma.locationPoint.findMany({
      where: { tripId, userId, source: PointSource.ROUTE_FILL },
      select: { latitude: true, longitude: true },
    });
    const near = points.some(
      (p) => segLenKm({ lat, lng }, { lat: p.latitude, lng: p.longitude }) <= 25,
    );
    return { near };
  }

  /**
   * Removes ONE drawn stretch: the run of auto-drawn points nearest where you
   * pressed. A drawn route is a contiguous run in time, so finding the closest
   * point and walking outwards over its neighbours picks out exactly the
   * stretch you meant and leaves every other one alone.
   */
  async clearRouteFillNear(
    tripId: string,
    userId: string,
    lng: number,
    lat: number,
  ): Promise<{ deleted: number }> {
    await this.trips.getForEditor(tripId, userId);
    const points = await this.prisma.locationPoint.findMany({
      where: { tripId, userId },
      orderBy: { recordedAt: 'asc' },
      select: { id: true, latitude: true, longitude: true, source: true },
    });

    let nearest = -1;
    let best = Number.POSITIVE_INFINITY;
    points.forEach((p, i) => {
      if (p.source !== PointSource.ROUTE_FILL) return;
      const d = segLenKm({ lat, lng }, { lat: p.latitude, lng: p.longitude });
      if (d < best) {
        best = d;
        nearest = i;
      }
    });
    if (nearest === -1 || best > 25) {
      throw new BadRequestException(coded('Geen getekende route in de buurt.', 'route.noDrawnNear'));
    }

    let from = nearest;
    while (from > 0 && points[from - 1]!.source === PointSource.ROUTE_FILL) from -= 1;
    let to = nearest;
    while (to < points.length - 1 && points[to + 1]!.source === PointSource.ROUTE_FILL) to += 1;

    const ids = points.slice(from, to + 1).map((p) => p.id);
    const { count } = await this.prisma.locationPoint.deleteMany({ where: { id: { in: ids } } });
    return { deleted: count };
  }

  /** Remove only the auto-drawn road routes (+ legacy manual fills). Real
   *  tracked/imported GPS is kept. */
  async clearRouteFills(tripId: string, userId: string): Promise<{ deleted: number }> {
    await this.trips.getForEditor(tripId, userId);
    const { count } = await this.prisma.locationPoint.deleteMany({
      where: { tripId, userId, source: { in: [PointSource.ROUTE_FILL, PointSource.MANUAL] } },
    });
    return { deleted: count };
  }

  /** Latest recent fix per travelling member — for the live "who's where" map. */
  async getLiveFixes(tripId: string, userId: string): Promise<LiveFix[]> {
    await this.trips.getForMember(tripId, userId);
    const rows = await this.prisma.$queryRaw<
      {
        userId: string;
        displayName: string;
        avatarMime: string | null;
        lat: number;
        lng: number;
        recordedAt: Date;
        accuracy: number | null;
      }[]
    >`
      SELECT DISTINCT ON (lp."userId")
        lp."userId",
        u."displayName",
        u."avatarMime",
        ST_Y(lp.geom::geometry) AS lat,
        ST_X(lp.geom::geometry) AS lng,
        lp."recordedAt",
        lp.accuracy
      FROM location_points lp
      JOIN users u ON u.id = lp."userId"
      WHERE lp."tripId" = ${tripId}::uuid
        AND lp."recordedAt" > now() - interval '2 days'
      ORDER BY lp."userId", lp."recordedAt" DESC
    `;
    return rows.map((r) => ({
      userId: r.userId,
      displayName: r.displayName,
      hasAvatar: r.avatarMime !== null,
      latitude: r.lat,
      longitude: r.lng,
      recordedAt: r.recordedAt.toISOString(),
      accuracy: r.accuracy,
    }));
  }

  async getRoutesUnchecked(
    tripId: string,
    options: { userIds?: string[]; tolerance?: number; includePhotos?: boolean; day?: string } = {},
  ): Promise<RouteCollection> {

    const tolerance = Math.min(Math.abs(options.tolerance ?? DEFAULT_TOLERANCE), MAX_TOLERANCE);
    const includePhotos = options.includePhotos ?? true;
    const userFilter =
      options.userIds && options.userIds.length > 0
        ? Prisma.sql`AND "userId" = ANY(${options.userIds}::uuid[])`
        : Prisma.empty;

    // One day of the trip instead of all of it. Both sources are filtered, or
    // a day would show its photos strung onto the whole trip's line.
    const day = options.day ? dayBounds(options.day) : null;
    const pointDayFilter = day
      ? Prisma.sql`AND "recordedAt" >= ${day.from} AND "recordedAt" < ${day.to}`
      : Prisma.empty;
    const photoDayFilter = day
      ? Prisma.sql`AND "takenAt" >= ${day.from} AND "takenAt" < ${day.to}`
      : Prisma.empty;

    // What was recorded in the air is the flight's own dotted line, not this one (flown-fixes.ts).
    const trip = await this.prisma.trip.findUnique({
      where: { id: tripId },
      select: { id: true, startDate: true, stops: { select: PLAN_STOP_SELECT } },
    });
    const onGround = notFlown(trip ? await flownIds(this.prisma, [trip]) : []);

    const photoSource = includePhotos
      ? Prisma.sql`
          UNION ALL
          SELECT "userId", "takenAt" AS t, geom
          FROM media_refs
          WHERE "tripId" = ${tripId}::uuid AND geom IS NOT NULL ${userFilter} ${photoDayFilter} ${onGround}`
      : Prisma.empty;

    const rows = await this.prisma.$queryRaw<
      { userId: string; displayName: string; lat: number; lng: number }[]
    >`
      WITH pts AS (
        SELECT "userId", "recordedAt" AS t, geom
        FROM location_points
        WHERE "tripId" = ${tripId}::uuid ${userFilter} ${pointDayFilter} ${onGround}
        ${photoSource}
      )
      SELECT
        p."userId",
        u."displayName",
        ST_Y(p.geom::geometry) AS lat,
        ST_X(p.geom::geometry) AS lng
      FROM pts p
      JOIN users u ON u.id = p."userId"
      ORDER BY p."userId", p.t
    `;

    const byUser = new Map<string, { displayName: string; coords: [number, number][] }>();
    for (const row of rows) {
      const entry = byUser.get(row.userId) ?? { displayName: row.displayName, coords: [] };
      entry.coords.push([row.lng, row.lat]);
      byUser.set(row.userId, entry);
    }

    const features = [];
    for (const [userId, { displayName, coords }] of byUser) {
      if (coords.length < 2) continue;
      // Standing somewhere sprays fixes in a small web around one spot; each
      // such run collapses to its own centre, so a stay is a point on the line
      // instead of a scribble. Then the usual simplify thins the rest.
      const line = simplifyLine(collapseStays(coords), tolerance);
      if (line.length < 2) continue;
      features.push({
        type: 'Feature' as const,
        geometry: { type: 'LineString', coordinates: line } as unknown,
        properties: { userId, displayName, pointCount: coords.length },
      });
    }

    return { type: 'FeatureCollection', features };
  }
}

/** The UTC day a `YYYY-MM-DD` string stands for. */
function dayBounds(day: string): { from: Date; to: Date } {
  const from = new Date(`${day}T00:00:00.000Z`);
  if (Number.isNaN(from.getTime())) {
    throw new BadRequestException('day must be YYYY-MM-DD');
  }
  return { from, to: new Date(from.getTime() + 86_400_000) };
}

/** Radius (metres) within which consecutive fixes count as the same place. */
const STAY_RADIUS_M = 75;

/**
 * Replaces every run of consecutive points that stays inside STAY_RADIUS_M of
 * where the run began by the average of that run.
 */
function collapseStays(coords: [number, number][]): [number, number][] {
  const out: [number, number][] = [];
  let anchor = coords[0]!;
  let sumLng = 0;
  let sumLat = 0;
  let n = 0;

  const close = (): void => {
    if (n > 0) out.push([sumLng / n, sumLat / n]);
  };

  for (const c of coords) {
    const away =
      segLenKm({ lat: anchor[1], lng: anchor[0] }, { lat: c[1], lng: c[0] }) * 1000 >
      STAY_RADIUS_M;
    if (away) {
      close();
      anchor = c;
      sumLng = 0;
      sumLat = 0;
      n = 0;
    }
    sumLng += c[0];
    sumLat += c[1];
    n += 1;
  }
  close();
  return out;
}

/** Douglas-Peucker with the tolerance in degrees, as ST_Simplify used it. */
function simplifyLine(coords: [number, number][], tolerance: number): [number, number][] {
  if (coords.length < 3 || tolerance <= 0) return coords;
  const keep = new Array<boolean>(coords.length).fill(false);
  keep[0] = true;
  keep[coords.length - 1] = true;

  const stack: [number, number][] = [[0, coords.length - 1]];
  while (stack.length > 0) {
    const [first, last] = stack.pop()!;
    let index = -1;
    let far = tolerance;
    for (let i = first + 1; i < last; i++) {
      const d = perpDistanceDeg(coords[i]!, coords[first]!, coords[last]!);
      if (d > far) {
        far = d;
        index = i;
      }
    }
    if (index === -1) continue;
    keep[index] = true;
    stack.push([first, index], [index, last]);
  }
  return coords.filter((_, i) => keep[i]);
}

function perpDistanceDeg(
  p: [number, number],
  a: [number, number],
  b: [number, number],
): number {
  const dx = b[0] - a[0];
  const dy = b[1] - a[1];
  const len2 = dx * dx + dy * dy;
  if (len2 === 0) return Math.hypot(p[0] - a[0], p[1] - a[1]);
  let t = ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / len2;
  t = Math.max(0, Math.min(1, t));
  return Math.hypot(p[0] - (a[0] + t * dx), p[1] - (a[1] + t * dy));
}

type Pt = { lat: number; lng: number };

/**
 * A point on the timeline a drawn stretch can hang off.
 *
 * Which kind it is decides what may be done with it. A `fix` is a moment the
 * tracker recorded and a drawing may replace it; a `photo` is a place somebody
 * stood and is never touched; a `plan` is a date at midnight, not a moment, and
 * must not be trusted to say when a train passed anywhere.
 */
type Anchor = { t: Date; lat: number; lng: number; kind: 'fix' | 'photo' | 'plan' };

/** The stretch a drawing fills in: its two ends, and the real fixes inside it. */
type Gap = { a: Anchor; b: Anchor; inner: Anchor[] };

/**
 * Which straight stretch of the line was pressed.
 *
 * Returns the index of the far end, so the pair is (merged[i - 1], merged[i]).
 * Two fixes on the same street corner are not a stretch anybody means, so a
 * gap has to be at least a kilometre and a half long to be offered.
 */
function nearestGap(merged: Anchor[], lng: number, lat: number): number {
  let best: { i: number; d: number } | null = null;
  for (let i = 1; i < merged.length; i++) {
    const a = merged[i - 1]!;
    const b = merged[i]!;
    if (segLenKm(a, b) < 1.5) continue;
    const d = pointToSegKm({ lat, lng }, a, b);
    if (!best || d < best.d) best = { i, d };
  }
  if (!best || best.d > 60) {
    throw new BadRequestException(
      coded('Geen recht stuk in de buurt om aan te vullen.', 'route.noStraightNear'),
    );
  }
  return best.i;
}

/**
 * The whole train ride, not the half of it that was pressed.
 *
 * A phone in a train is not perfectly silent: somewhere past Zaragoza it
 * catches one fix, and that single point cuts the journey into two straight
 * stretches. Filling in the one that was pressed left the other standing, a
 * long line running off to a spot in the middle of Aragon.
 *
 * So the ends are found from the stations instead. From the press, the line is
 * walked outwards for as long as each step gets closer to the platform it is
 * heading for, and stopped where it starts moving away again. That point is
 * the last moment you were at the station, and everything past it is the ride.
 *
 * It is done by getting warmer rather than by a radius, because a radius has to
 * be guessed and guesses it wrong both ways: too small and the last fix before
 * boarding falls outside it, leaving half the straight line standing; too big
 * and it reaches back into the day before. Getting warmer needs no number, and
 * it stops of its own accord at the right place.
 */
function stationSpan(
  merged: Anchor[],
  cut: number,
  dep: { lng: number; lat: number },
  arr: { lng: number; lat: number },
): Gap {
  // A step has to be a real improvement; without this, GPS noise around one
  // spot decides the answer.
  const CLOSER_KM = 0.5;

  let start = cut - 1;
  for (let i = start - 1; i >= 0; i--) {
    if (segLenKm(merged[i]!, dep) > segLenKm(merged[start]!, dep) - CLOSER_KM) break;
    start = i;
  }
  let end = cut;
  for (let i = end + 1; i < merged.length; i++) {
    if (segLenKm(merged[i]!, arr) > segLenKm(merged[end]!, arr) - CLOSER_KM) break;
    end = i;
  }
  return { a: merged[start]!, b: merged[end]!, inner: merged.slice(start + 1, end) };
}

/**
 * When each point of a drawn line was passed.
 *
 * Spread along the line's own length rather than by counting points, so a
 * stretch the router drew in fine detail does not appear to have taken longer
 * than a straight one. A photograph taken inside the stretch is a place and a
 * moment that are both known, so the line is pinned to it: the times before it
 * and after it are worked out separately, and the drawn route passes that place
 * at the hour the picture says it did.
 */
function spreadTimes(line: [number, number][], gap: Gap): number[] {
  const cum = [0];
  for (let i = 1; i < line.length; i++) {
    cum.push(cum[i - 1]! + segLenKm(pt(line[i - 1]!), pt(line[i]!)));
  }
  const total = cum[cum.length - 1] || 1;

  // The moments that are known, in order along the line: the two ends, plus
  // every real fix inside, placed where it comes closest to the drawn route.
  const pins: { at: number; t: number }[] = [{ at: 0, t: gap.a.t.getTime() }];
  for (const fix of gap.inner.filter((p) => p.kind === 'photo')) {
    let best = { i: 0, d: Number.POSITIVE_INFINITY };
    for (let i = 0; i < line.length; i++) {
      const d = segLenKm(pt(line[i]!), fix);
      if (d < best.d) best = { i, d };
    }
    const at = cum[best.i]!;
    const t = fix.t.getTime();
    const last = pins[pins.length - 1]!;
    // Only if it moves both the place and the clock forward — a fix that says
    // the train was in two places at once is not something to pin to.
    if (at > last.at && t > last.t) pins.push({ at, t });
  }
  const endT = gap.b.t.getTime();
  while (pins.length > 1 && pins[pins.length - 1]!.t >= endT) pins.pop();
  pins.push({ at: total, t: endT });

  const first = gap.a.t.getTime();
  return cum.map((at) => {
    let k = 0;
    while (k < pins.length - 2 && pins[k + 1]!.at < at) k += 1;
    const lo = pins[k]!;
    const hi = pins[k + 1]!;
    const span = hi.at - lo.at || 1;
    const t = lo.t + ((at - lo.at) / span) * (hi.t - lo.t);
    // Strictly between the two ends: a drawn point sharing a timestamp with the
    // fix it hangs off leaves the order of the two of them to chance.
    return Math.min(endT - 1, Math.max(first + 1, t));
  });
}

/** A drawn [lng,lat] as the {lat,lng} the distance helpers speak. */
function pt(c: [number, number]): Pt {
  return { lng: c[0], lat: c[1] };
}

/** Local equirectangular scale (km per degree) around a latitude. */
function scale(lat: number): [number, number] {
  return [111.32 * Math.cos((lat * Math.PI) / 180), 110.57];
}

function segLenKm(a: Pt, b: Pt): number {
  const [kx, ky] = scale((a.lat + b.lat) / 2);
  return Math.hypot((b.lng - a.lng) * kx, (b.lat - a.lat) * ky);
}

function pointToSegKm(p: Pt, a: Pt, b: Pt): number {
  const [kx, ky] = scale(p.lat);
  const px = p.lng * kx;
  const py = p.lat * ky;
  const ax = a.lng * kx;
  const ay = a.lat * ky;
  const bx = b.lng * kx;
  const by = b.lat * ky;
  const dx = bx - ax;
  const dy = by - ay;
  const len2 = dx * dx + dy * dy || 1;
  let t = ((px - ax) * dx + (py - ay) * dy) / len2;
  t = Math.max(0, Math.min(1, t));
  return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
}

/** Keyless OSM routing (public OSRM). Returns the road polyline as [lng,lat][]. */
async function osrmRoute(
  a: [number, number],
  b: [number, number],
): Promise<[number, number][]> {
  const url =
    `https://router.project-osrm.org/route/v1/driving/` +
    `${a[0]},${a[1]};${b[0]},${b[1]}?overview=simplified&geometries=geojson`;
  const res = await fetch(url, { signal: AbortSignal.timeout(12_000) });
  if (!res.ok) return [];
  const json = (await res.json()) as {
    routes?: { geometry?: { coordinates?: [number, number][] } }[];
  };
  return json.routes?.[0]?.geometry?.coordinates ?? [];
}

/**
 * Keyless rail routing over the OSM track network (public train-profile OSRM
 * at signal.eu.org). Returns the rail polyline as [lng,lat][].
 *
 * Europe only — that is the only region the service publishes — so anything
 * outside it comes back empty and the caller says so rather than drawing a
 * line down a motorway and calling it a train.
 */
async function railRoute(
  a: [number, number],
  b: [number, number],
): Promise<[number, number][]> {
  const url =
    `https://signal.eu.org/osm/eu/route/v1/train/` +
    `${a[0]},${a[1]};${b[0]},${b[1]}?overview=full&geometries=geojson`;
  const res = await fetch(url, { signal: AbortSignal.timeout(20_000) }).catch(() => null);
  if (!res?.ok) return [];
  const json = (await res.json()) as {
    routes?: { geometry?: { coordinates?: [number, number][] } }[];
  };
  return json.routes?.[0]?.geometry?.coordinates ?? [];
}

/** Evenly reduce a polyline to at most `max` points (endpoints kept). */
function downsample(pts: [number, number][], max: number): [number, number][] {
  if (pts.length <= max) return pts;
  const step = pts.length / max;
  const out: [number, number][] = [];
  for (let i = 0; i < max; i++) out.push(pts[Math.floor(i * step)]!);
  return out;
}

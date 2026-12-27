import { TripsService } from './trips.service';

/** The line the globe draws for a trip nobody tracked: from its photos, without those made in the plane. */
const YEREVAN: [number, number] = [44.5126, 40.1777];
const photos = [
  { id: 'gate', t: '2026-12-16T17:30:00Z', at: [5.3745, 51.4501] },
  // A few in a row: three or fewer at an end are dropped as snaps from home already.
  { id: 'window1a', t: '2026-12-16T19:10:00Z', at: [11.2, 49.6] },
  { id: 'window1b', t: '2026-12-16T19:11:00Z', at: [11.4, 49.5] },
  { id: 'window1c', t: '2026-12-16T19:12:00Z', at: [11.6, 49.4] },
  { id: 'window1d', t: '2026-12-16T19:13:00Z', at: [11.8, 49.3] },
  { id: 'window2', t: '2026-12-16T20:20:00Z', at: [24.9, 44.8] },
  { id: 'window3', t: '2026-12-16T21:30:00Z', at: [37.1, 41.4] },
  { id: 'city', t: '2026-12-17T08:00:00Z', at: YEREVAN },
  { id: 'gorge', t: '2026-12-18T10:00:00Z', at: [44.77, 40.13] },
  { id: 'lake', t: '2026-12-19T11:00:00Z', at: [45.01, 40.56] },
  { id: 'market', t: '2026-12-20T09:00:00Z', at: [44.51, 40.18] },
];
const stop = (id: string, name: string, orderIndex: number, more: object) => ({
  id, tripId: 't1', name, orderIndex, nights: 0, parentStopId: null, dayTripDate: null, travelMode: 'FLIGHT', fromAirport: null,
  toAirport: null, viaAirports: [], hideLeg: false, latitude: null, longitude: null, countryCode: null, ...more,
});

async function listed(stops: object[]) {
  const trip = { id: 't1', title: 'Yerevan', startDate: new Date('2026-12-16T00:00:00Z'), endDate: new Date('2026-12-23T00:00:00Z'), ownerId: 'u1',
    coverMediaId: null, markerLat: null, markerLng: null, members: [], mediaRefs: [], stops };
  const prisma = {
    trip: { findMany: jest.fn().mockResolvedValue([trip]) },
    stop: { findMany: jest.fn().mockResolvedValue(stops) },
    mediaRef: { findMany: jest.fn().mockResolvedValue(photos.map((p) => ({ id: p.id, tripId: 't1', longitude: p.at[0], latitude: p.at[1] }))) },
    // The photos around the flights, when there are any; nothing was tracked.
    $queryRaw: jest.fn().mockImplementation(async (sql: TemplateStringsArray | { sql: string }) => {
      const text = Array.isArray(sql) ? sql.join('?') : (sql as { sql: string }).sql;
      if (!text.includes('media_refs')) return [];
      return photos.map((p) => ({ id: p.id, tripId: 't1', userId: 'u1', t: new Date(p.t), lng: p.at[0], lat: p.at[1], source: null }));
    }),
  };
  const [trip1] = await new TripsService(prisma as never, {} as never).listForUser('u1');
  return trip1!;
}

const PLAN = [
  stop('out', 'Yerevan', 0, { fromAirport: 'EIN', toAirport: 'EVN', nights: 7, longitude: YEREVAN[0], latitude: YEREVAN[1], countryCode: 'AM' }),
  stop('home', 'Terugreis', 1, { fromAirport: 'EVN', toAirport: 'EIN' }),
];

describe('the globe line of a trip without tracking', () => {
  it('leaves out the photos made in the plane', async () => {
    const trip = await listed(PLAN);
    expect(trip.routePath).toEqual([[YEREVAN, [44.77, 40.13], [45.01, 40.56], [44.51, 40.18]]]);
    expect(trip.flightPath).toHaveLength(2);
  });

  it('keeps every photo when the plan has no flight', async () => {
    const trip = await listed([]);
    expect(trip.routePath?.[0]).toContainEqual([24.9, 44.8]);
  });
});

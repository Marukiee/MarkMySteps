import { describe, expect, it } from 'vitest';
import {
  EMPHASIZED,
  KNOWN,
  reachPercent,
  STANDARD,
  bearingTo,
  cityTrip,
  circleFill,
  destination,
  kmBetween,
  makeReachPlan,
  mercY,
  landRing,
  pieces,
  reachTurn,
  rimRing,
  sea,
  wrap180,
  type LonLat,
  type ReachEnv,
} from './reach';

// No countries, no dictionary: the plan only needs words back, so these just echo.
const env: ReachEnv = {
  countryAt: () => null,
  countryName: (code) => code.toUpperCase(),
  seaName: (id) => id,
  away: (km, city) => `${km} from ${city}`,
};

const AMSTERDAM: LonLat = [4.895, 52.37];

describe('great circle maths', () => {
  it('goes out a distance and measures the same distance back', () => {
    const theta = 3500 / 6371;
    const there = destination(AMSTERDAM, 120, theta);
    expect(kmBetween(AMSTERDAM, there)).toBeCloseTo(3500, 3);
    // And the way back from there points at the start again.
    const back = bearingTo(there, AMSTERDAM);
    const again = destination(there, back, theta);
    expect(kmBetween(again, AMSTERDAM)).toBeLessThan(0.01);
  });

  it('keeps longitudes inside a half turn each way', () => {
    expect(wrap180(190)).toBeCloseTo(-170, 9);
    expect(wrap180(-190)).toBeCloseTo(170, 9);
    expect(wrap180(360)).toBeCloseTo(0, 9);
  });

  it('runs the easing curves from 0 to 1 and rising', () => {
    for (const ease of [EMPHASIZED, STANDARD]) {
      expect(ease(0)).toBe(0);
      expect(ease(1)).toBe(1);
      let last = 0;
      for (let i = 1; i <= 20; i++) {
        const v = ease(i / 20);
        expect(v).toBeGreaterThanOrEqual(last);
        last = v;
      }
    }
    // The emphasized curve is quick off the mark.
    expect(EMPHASIZED(0.25)).toBeGreaterThan(0.5);
  });

  it('names seas by their boxes', () => {
    expect(sea(10, 80)).toBe('arctic');
    expect(sea(-40, 30)).toBe('atlantic');
    expect(sea(-150, 0)).toBe('pacific');
  });
});

describe('a plan from Amsterdam', () => {
  const km = 3300;
  const east = destination(AMSTERDAM, 100, 1200 / 6371);
  const plan = makeReachPlan(km, [AMSTERDAM, east], [], env);

  it('ends at a known city about as far away as the trip was long', () => {
    expect(plan).not.toBeNull();
    const reach = km;
    const tol = reach * 0.06 + 15;
    // There is a city in range at all, or the test says nothing.
    expect(KNOWN.some((c) => Math.abs(kmBetween(AMSTERDAM, c.at) - reach) <= tol)).toBe(true);
    const city = KNOWN.find((c) => c.name === plan!.endTitle);
    expect(city).toBeDefined();
    expect(Math.abs(kmBetween(AMSTERDAM, city!.at) - reach)).toBeLessThanOrEqual(tol);
    // The line itself is exactly as long as the trip.
    expect(kmBetween(AMSTERDAM, plan!.end)).toBeCloseTo(km, 3);
  });

  it('names where it starts and lists the end first among the spots', () => {
    expect(plan!.startName).toBe('Amsterdam');
    expect(plan!.spots[0]!.name).toBe(plan!.endTitle);
    expect(plan!.spots.length).toBe(plan!.cities.length + 1);
  });

  it('has no circle once the line is longer than half the earth', () => {
    const far = makeReachPlan(25000, [AMSTERDAM, east], [], env)!;
    expect(far.everywhere).toBe(true);
    expect(far.cities).toEqual([]);
  });

  it('returns nothing without kilometres or a route', () => {
    expect(makeReachPlan(0, [AMSTERDAM], [], env)).toBeNull();
    expect(makeReachPlan(100, [], [], env)).toBeNull();
  });
});

describe('places round the circle', () => {
  it('are at most ten, in directions at least 26 degrees apart', () => {
    const plan = makeReachPlan(5000, [AMSTERDAM, destination(AMSTERDAM, 80, 2000 / 6371)], [], env)!;
    expect(plan.cities.length).toBeLessThanOrEqual(10);
    const bearings = [plan.bearing, ...plan.cities.map((c) => c.bearing)];
    for (let i = 0; i < bearings.length; i++) {
      for (let j = i + 1; j < bearings.length; j++) {
        expect(Math.abs(wrap180(bearings[i]! - bearings[j]!))).toBeGreaterThanOrEqual(26);
      }
    }
    // Each sits on the circle itself, in its own direction.
    for (const c of plan.cities) expect(kmBetween(AMSTERDAM, c.at)).toBeCloseTo(5000, 3);
  });

  it('fill the north from Amsterdam at 1852 km, where it stood empty (Mark)', () => {
    const plan = makeReachPlan(1852, [AMSTERDAM, destination(AMSTERDAM, 220, 1852 / 6371)], [], env)!;
    const names = plan.cities.map((c) => c.name);
    expect(names).toEqual(expect.arrayContaining(['Lofoten', 'Joensuu']));
  });
});

describe('lines over the antimeridian', () => {
  it('are cut in pieces that carry on from the other side of the map', () => {
    // Along the equator eastwards from the start's meridian, in steps of 30 degrees, all the way to 330.
    const out = pieces(12, 0, (i) => [wrap180(i * 30), 0]);
    expect(out.length).toBe(2);
    // The second piece picks up where the first left the map, one world over.
    expect(out[1]![0]).toBeCloseTo(0.75 - 1, 9);
    // Neither piece strays far past the edge of the middle world.
    for (const pc of out) {
      for (let i = 0; i < pc.length / 2; i++) expect(Math.abs(pc[2 * i]!)).toBeLessThanOrEqual(0.9);
    }
  });

  it('leave out what is near the poles', () => {
    const out = pieces(4, 0, (i) => [i, i < 2 ? 89 : 10]);
    expect(out.length).toBe(1);
    expect(out[0]!.length).toBe(4);
    expect(mercY(89)).toBe(mercY(85));
  });
});

describe('the filled circle', () => {
  it('is one ring for a small circle and even-odd with a cover for more than half the earth', () => {
    const small = makeReachPlan(2000, [AMSTERDAM, destination(AMSTERDAM, 90, 500 / 6371)], [], env)!;
    const smallFill = circleFill(small, rimRing(small, 360), 0);
    expect(smallFill.evenOdd).toBe(false);
    expect(smallFill.subpaths.length).toBe(1);
    const big = makeReachPlan(15000, [AMSTERDAM, destination(AMSTERDAM, 90, 500 / 6371)], [], env)!;
    const bigFill = circleFill(big, rimRing(big, 360), 0);
    expect(bigFill.evenOdd).toBe(true);
    expect(bigFill.subpaths.length).toBe(2);
  });
});

describe('reachTurn', () => {
  // Reykjavik, 6,616 km: the circle runs round the north pole.
  const far = { start: [-21.94, 64.15] as LonLat, theta: 6616 / 6371 };
  it('goes round the south, past the places on the map, not over the pole', () => {
    // Kabul lies east-north-east, Las Vegas west-north-west: the short way is over the pole.
    const turn = reachTurn(far, 70, -60);
    expect(turn).toBeCloseTo(230);
  });
  it('takes the short way when that stays away from the pole', () => {
    expect(reachTurn(far, 120, 200)).toBeCloseTo(80);
  });
  it('takes the short way for a short line', () => {
    expect(reachTurn({ start: [-9.14, 38.72], theta: 312 / 6371 }, 70, -60)).toBeCloseTo(-130);
  });
  it('avoids the south pole from the southern half', () => {
    expect(reachTurn({ start: [151.2, -33.9], theta: 9000 / 6371 }, 150, -150)).toBeCloseTo(-300);
  });
});

describe('landRing', () => {
  it('puts a ring that starts past the far edge back on this world', () => {
    // A ring from Kamchatka round to Africa, seen from Reykjavik: it used to land a whole world to the left.
    const ring: LonLat[] = [[170, 60], [100, 70], [30, 0], [10, 20], [100, 40], [170, 60]];
    const pts = landRing(ring, -21.94)!;
    const xs = pts.filter((_, i) => i % 2 === 0);
    expect(Math.min(...xs)).toBeGreaterThan(-0.5);
    expect(Math.max(...xs)).toBeLessThan(1);
  });
});

describe('cityTrip', () => {
  const schiphol: LonLat = [4.76, 52.31];
  const stop = (name: string, lng: number, lat: number, nights: number, extra: object = {}) => ({
    name,
    longitude: lng,
    latitude: lat,
    nights,
    ...extra,
  });

  it('is one city far from home, worth the distance from home', () => {
    const c = cityTrip([stop('Lissabon', -9.14, 38.72, 3)], schiphol)!;
    expect(c.name).toBe('Lissabon');
    expect(Math.abs(c.km - 1852)).toBeLessThan(15);
  });

  it('is not a trip with stops far apart', () => {
    expect(cityTrip([stop('Marrakech', -7.99, 31.63, 3), stop('Aït Benhaddou', -7.13, 31.05, 2)], schiphol)).toBeNull();
  });

  it('is not a city near home', () => {
    expect(cityTrip([stop('Utrecht', 5.12, 52.09, 2)], schiphol)).toBeNull();
    expect(cityTrip([], schiphol)).toBeNull();
  });

  it('ignores way-out legs and day trips', () => {
    const c = cityTrip(
      [
        stop('Heenvlucht', 4.76, 52.31, 0),
        stop('Lissabon', -9.14, 38.72, 3),
        stop('Sintra', -9.38, 38.8, 0, { parentStopId: 'x' }),
        stop('Zonder', 0, 0, 9, { latitude: null, longitude: null }),
      ],
      schiphol,
    );
    expect(c?.name).toBe('Lissabon');
  });
});

describe('reachPercent', () => {
  it('gives whole per cents from 1% up', () => {
    expect(reachPercent(0.0462, 'nl-NL')).toBe('5%');
    expect(reachPercent(0.00996, 'nl-NL')).toBe('1%');
    expect(reachPercent(0.2093, 'nl-NL')).toBe('21%');
  });

  it('gives one figure that counts below it (Mark)', () => {
    expect(reachPercent(0.0046, 'nl-NL')).toBe('0,5%');
    expect(reachPercent(0.000986, 'nl-NL')).toBe('0,1%');
    expect(reachPercent(0.0002, 'nl-NL')).toBe('0,02%');
    expect(reachPercent(0.0000154, 'nl-NL')).toBe('0,002%');
    expect(reachPercent(0.0000001, 'nl-NL')).toBe('<0,001%');
    expect(reachPercent(0, 'nl-NL')).toBe('0%');
    expect(reachPercent(0.0046, 'en-GB')).toBe('0.5%');
  });
});

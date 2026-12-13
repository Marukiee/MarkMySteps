/**
 * How far a trip would have taken you in one straight line: the maths behind the km page (Mark, December 2026).
 * A port of Reach.kt on Android (and ReachView.swift on iOS), kept free of the DOM and of React so it can be
 * tested on its own and the page only has to draw what comes out.
 *
 * On a flat Mercator map, like the trip's own: on a globe a circle of thousands of kilometres hugs the edge and
 * looks like nearly the whole earth. Longer than half the earth round, every place is in reach, so then the line
 * simply goes round, lap after lap.
 *
 * Map coordinates ("world widths"): x is longitude over 360 with the start's meridian at 0, y is Mercator over
 * 2 pi. Lines come out as flat [x0, y0, x1, y1, ...] arrays so a few thousand points stay cheap.
 */

/** [longitude, latitude] in degrees, as GeoJSON and the rest of the app have it. */
export type LonLat = [lon: number, lat: number];

export const EARTH_KM = 6371;
export const ROUND_KM = 40075;
export const DEG = Math.PI / 180;
const MAX_LAT = 85;
/** Lines stop short of the poles, where a flat map stretches them out of all proportion. */
export const PEN_Y = mercY(84);
export const TOP_Y = mercY(MAX_LAT);

/* ---- Curves ---- */

/**
 * A CSS-style cubic bezier as a function of time. x(t) only rises, so halving the interval finds t safely;
 * 24 rounds is far below a pixel.
 */
export function cubicBezier(x1: number, y1: number, x2: number, y2: number): (x: number) => number {
  const bez = (t: number, a: number, b: number) => {
    const u = 1 - t;
    return 3 * u * u * t * a + 3 * u * t * t * b + t * t * t;
  };
  return (x) => {
    if (x <= 0) return 0;
    if (x >= 1) return 1;
    let lo = 0;
    let hi = 1;
    let t = x;
    for (let i = 0; i < 24; i++) {
      t = (lo + hi) / 2;
      if (bez(t, x1, x2) < x) lo = t;
      else hi = t;
    }
    return bez(t, y1, y2);
  };
}

/** Material's emphasized and standard curves, as Reach.kt has them. */
export const EMPHASIZED = cubicBezier(0.2, 0, 0, 1);
export const STANDARD = cubicBezier(0.4, 0, 0.2, 1);

/** 0 to 1 with a little overshoot, for something that pops into place. */
export function popOut(t: number): number {
  const c = 1.7;
  const x = t - 1;
  return 1 + (c + 1) * x * x * x + c * x * x;
}

/* ---- Geometry ---- */

export function wrap180(d: number): number {
  return ((((d % 360) + 540) % 360) + 360) % 360 - 180;
}

/**
 * How far the line turns from one place to the next, in degrees. The short way round, unless that swings it over the
 * pole on the start's side while it reaches up there: the flat map stretches that without end, so the line seemed to
 * grow and its tip left the map (Mark). Then it goes the other way, along the circle past the places on the map.
 */
export function reachTurn(plan: Pick<ReachPlan, 'start' | 'theta'>, from: number, to: number): number {
  const turn = wrap180(to - from);
  const lat = plan.start[1];
  if (plan.theta / DEG + Math.abs(lat) < 75) return turn;
  const pole = wrap180((lat >= 0 ? 0 : 180) - from);
  const crosses = turn > 0 ? pole > 0 && pole < turn : pole < 0 && pole > turn;
  return crosses ? turn - 360 * Math.sign(turn) : turn;
}

export function mercY(lat: number): number {
  const f = Math.min(MAX_LAT, Math.max(-MAX_LAT, lat)) * DEG;
  return Math.log(Math.tan(Math.PI / 4 + f / 2)) / (2 * Math.PI);
}

export function destination(from: LonLat, bearingDeg: number, theta: number): LonLat {
  const l1 = from[0] * DEG;
  const p1 = from[1] * DEG;
  const b = bearingDeg * DEG;
  const p2 = Math.asin(
    Math.min(1, Math.max(-1, Math.sin(p1) * Math.cos(theta) + Math.cos(p1) * Math.sin(theta) * Math.cos(b))),
  );
  const l2 =
    l1 + Math.atan2(Math.sin(b) * Math.sin(theta) * Math.cos(p1), Math.cos(theta) - Math.sin(p1) * Math.sin(p2));
  return [wrap180(l2 / DEG), p2 / DEG];
}

export function bearingTo(a: LonLat, b: LonLat): number {
  const p1 = a[1] * DEG;
  const p2 = b[1] * DEG;
  const dl = (b[0] - a[0]) * DEG;
  return Math.atan2(Math.sin(dl) * Math.cos(p2), Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl)) / DEG;
}

/** The angle between two points on the globe, in degrees. */
export function angleDeg(a: LonLat, b: LonLat): number {
  const p1 = a[1] * DEG;
  const p2 = b[1] * DEG;
  const d = Math.sin(p1) * Math.sin(p2) + Math.cos(p1) * Math.cos(p2) * Math.cos((b[0] - a[0]) * DEG);
  return Math.acos(Math.min(1, Math.max(-1, d))) / DEG;
}

export function kmBetween(a: LonLat, b: LonLat): number {
  return angleDeg(a, b) * DEG * EARTH_KM;
}

type Vec3 = [number, number, number];

function unit(p: LonLat): Vec3 {
  const l = p[0] * DEG;
  const f = p[1] * DEG;
  return [Math.cos(f) * Math.cos(l), Math.cos(f) * Math.sin(l), Math.sin(f)];
}

function lonLatOf(v: Vec3): LonLat {
  return [Math.atan2(v[1], v[0]) / DEG, Math.atan2(v[2], Math.sqrt(v[0] * v[0] + v[1] * v[1])) / DEG];
}

/** The point t of the way from a to b along the globe. */
function slerp(a: Vec3, b: Vec3, t: number): Vec3 {
  const dot = Math.min(1, Math.max(-1, a[0] * b[0] + a[1] * b[1] + a[2] * b[2]));
  const w = Math.acos(dot);
  if (w < 1e-9) return a;
  const s = Math.sin(w);
  if (s < 1e-6) {
    // Almost opposite: go straight through, then push back out to the surface.
    const x = a[0] + (b[0] - a[0]) * t;
    const y = a[1] + (b[1] - a[1]) * t;
    const z = a[2] + (b[2] - a[2]) * t;
    const n = Math.max(1e-9, Math.sqrt(x * x + y * y + z * z));
    return [x / n, y / n, z / n];
  }
  const k1 = Math.sin((1 - t) * w) / s;
  const k2 = Math.sin(t * w) / s;
  return [k1 * a[0] + k2 * b[0], k1 * a[1] + k2 * b[1], k1 * a[2] + k2 * b[2]];
}

/** Where a route point lands part of the way to its place on the straight line (the line straightening out). */
export function straightening(plan: ReachPlan, i: number, t: number): LonLat {
  return lonLatOf(slerp(unit(plan.from[i]!), unit(plan.to[i]!), t));
}

/** Kilometres rounded to tens, for "250 km from Lima": a distance that is only a rough guide. */
export function groupKm(km: number): number {
  return Math.round(km / 10) * 10;
}

/* ---- Places ---- */

/*
 * Cities people know, to name the places near the circle and where the line ends. Airports are too many and too
 * small for that ("Cat Hill"), so a short list by hand: name, latitude, longitude. The same list as Android.
 */
const KNOWN_TEXT = `
Londen|51.507|-0.128;Parijs|48.857|2.352;Madrid|40.417|-3.704;Lissabon|38.722|-9.139;Rome|41.902|12.496;Berlijn|52.520|13.405
Wenen|48.208|16.373;Praag|50.075|14.438;Warschau|52.230|21.012;Stockholm|59.329|18.069;Oslo|59.914|10.752;Kopenhagen|55.676|12.568
Helsinki|60.170|24.938;Dublin|53.350|-6.260;Edinburgh|55.953|-3.189;Reykjavik|64.147|-21.943;Athene|37.984|23.728;Istanbul|41.008|28.978
Boedapest|47.498|19.040;Boekarest|44.427|26.103;Kyiv|50.450|30.523;Moskou|55.756|37.617;Sint-Petersburg|59.931|30.360;Barcelona|41.385|2.173
Milaan|45.464|9.190;Amsterdam|52.370|4.895;Brussel|50.850|4.352;Zürich|47.377|8.541;Sevilla|37.389|-5.984;Murmansk|68.970|33.075
Tromsø|69.649|18.956;Marrakesh|31.630|-7.990;Casablanca|33.573|-7.590;Tunis|36.806|10.181;Algiers|36.754|3.059;Caïro|30.044|31.236
Dakar|14.716|-17.467;Accra|5.604|-0.187;Lagos|6.524|3.379;Kinshasa|-4.441|15.266;Luanda|-8.839|13.289;Nairobi|-1.292|36.822
Addis Abeba|9.030|38.740;Kampala|0.348|32.582;Dar es Salaam|-6.792|39.208;Zanzibar|-6.165|39.199;Johannesburg|-26.204|28.047
Kaapstad|-33.925|18.424;Windhoek|-22.560|17.066;Antananarivo|-18.879|47.508;Khartoem|15.501|32.560;Timboektoe|16.766|-3.003
Praia|14.933|-23.513;Las Palmas|28.124|-15.430;Port Louis|-20.161|57.499;Harare|-17.829|31.052;Maputo|-25.969|32.573
Jeruzalem|31.769|35.216;Beiroet|33.894|35.502;Riyad|24.713|46.675;Dubai|25.205|55.271;Doha|25.285|51.531;Teheran|35.689|51.389
Bagdad|33.315|44.366;Bakoe|40.409|49.867;Tbilisi|41.715|44.827;Tasjkent|41.299|69.240;Almaty|43.222|76.851;Kabul|34.555|69.207
Karachi|24.861|67.010;Delhi|28.614|77.209;Mumbai|19.076|72.878;Bangalore|12.972|77.595;Chennai|13.083|80.270;Kolkata|22.573|88.364
Colombo|6.927|79.861;Malé|4.175|73.509;Kathmandu|27.717|85.324;Dhaka|23.810|90.413;Bangkok|13.756|100.502;Hanoi|21.028|105.854
Ho Chi Minhstad|10.823|106.630;Kuala Lumpur|3.139|101.687;Singapore|1.352|103.820;Jakarta|-6.209|106.846;Bali|-8.650|115.217
Manilla|14.600|120.984;Hongkong|22.320|114.170;Taipei|25.033|121.565;Shanghai|31.230|121.474;Peking|39.904|116.407;Seoul|37.567|126.978
Tokio|35.676|139.650;Ulaanbaatar|47.886|106.906;Novosibirsk|55.008|82.935;Irkoetsk|52.287|104.305;Jakoetsk|62.035|129.676
Vladivostok|43.115|131.886;Jekaterinenburg|56.838|60.597;Lhasa|29.652|91.172;Chengdu|30.573|104.066;Perth|-31.950|115.860
Darwin|-12.463|130.842;Sydney|-33.869|151.209;Melbourne|-37.814|144.963;Brisbane|-27.470|153.026;Auckland|-36.848|174.763
Christchurch|-43.532|172.636;Port Moresby|-9.443|147.180;Fiji|-18.124|178.450;Tahiti|-17.535|-149.570;Honolulu|21.307|-157.858
Guam|13.444|144.794;New York|40.713|-74.006;Washington|38.907|-77.037;Boston|42.360|-71.059;Chicago|41.878|-87.630
Toronto|43.653|-79.383;Montreal|45.502|-73.567;Atlanta|33.749|-84.388;Miami|25.762|-80.192;Houston|29.760|-95.370
Dallas|32.777|-96.797;Denver|39.739|-104.990;Las Vegas|36.170|-115.140;Los Angeles|34.052|-118.244;San Francisco|37.775|-122.419
Seattle|47.606|-122.332;Vancouver|49.283|-123.121;Calgary|51.045|-114.072;Anchorage|61.218|-149.900;Mexico-Stad|19.433|-99.133
Cancún|21.162|-86.851;Havana|23.114|-82.367;Curaçao|12.110|-68.932;Panama-Stad|8.983|-79.517;Bogotá|4.711|-74.072
Caracas|10.481|-66.904;Quito|-0.180|-78.468;Lima|-12.046|-77.043;La Paz|-16.490|-68.119;Santiago|-33.449|-70.669
Buenos Aires|-34.604|-58.382;Montevideo|-34.901|-56.164;São Paulo|-23.551|-46.633;Rio de Janeiro|-22.907|-43.173
Salvador|-12.978|-38.501;Recife|-8.048|-34.877;Manaus|-3.119|-60.022;Paramaribo|5.852|-55.204;Nuuk|64.181|-51.694
Ushuaia|-54.801|-68.303;Paaseiland|-27.113|-109.350;Bermuda|32.299|-64.790;Azoren|37.741|-25.676;Longyearbyen|78.223|15.627
Iqaluit|63.749|-68.522;New Orleans|29.951|-90.072;Halifax|44.649|-63.575;St. John's|47.562|-52.713;Kaapverdië|16.000|-24.000
`;

export interface KnownCity {
  name: string;
  at: LonLat;
}

export const KNOWN: KnownCity[] = KNOWN_TEXT.split(/[;\n]/).flatMap((entry) => {
  const f = entry.trim().split('|');
  if (f.length !== 3) return [];
  const lat = Number(f[1]);
  const lon = Number(f[2]);
  return [{ name: f[0]!, at: [lon, lat] as LonLat }];
});

/** The seas and oceans a line can end in, as ids; the words come from the dictionary (trip.reach.sea.*). */
export type SeaId =
  | 'arctic'
  | 'southern'
  | 'mediterranean'
  | 'black'
  | 'baltic'
  | 'north'
  | 'gulfMexico'
  | 'caribbean'
  | 'red'
  | 'persianGulf'
  | 'atlantic'
  | 'southChina'
  | 'indian'
  | 'pacific';

/** Seas by rough boxes: enough to say where out on the water a line ends. */
export function sea(lon: number, lat: number): SeaId {
  const atlanticWest = lat < -55 ? -65 : lat < 8 ? -70 : lat < 18 ? -84 : lat < 31 ? -98 : -100;
  const inLat = (a: number, b: number) => lat >= a && lat <= b;
  const inLon = (a: number, b: number) => lon >= a && lon <= b;
  if (lat > 66) return 'arctic';
  if (lat < -60) return 'southern';
  if (inLat(30, 46) && inLon(-6, 36.5)) return 'mediterranean';
  if (inLat(40.5, 47) && inLon(27, 42)) return 'black';
  if (inLat(53.5, 66) && inLon(9.5, 30.5)) return 'baltic';
  if (inLat(51, 61) && inLon(-4, 9.5)) return 'north';
  if (inLat(18, 31) && inLon(-98, -81)) return 'gulfMexico';
  if (inLat(8, 18) && inLon(atlanticWest, -60)) return 'caribbean';
  if (inLat(12, 30) && inLon(32, 43.5)) return 'red';
  if (inLat(24, 30.5) && inLon(47.5, 56.5)) return 'persianGulf';
  if (inLon(atlanticWest, 20)) return 'atlantic';
  if (inLat(0, 23) && inLon(105, 121)) return 'southChina';
  if (lat < 30 && inLon(20, 120)) return 'indian';
  if (lat < -10 && inLon(120, 147)) return 'indian';
  return 'pacific';
}

/* ---- The plan ---- */

/** A place on the circle: its name, where the line would end there, the way to it, its flag and the line under it. */
export interface ReachSpot {
  name: string;
  at: LonLat;
  bearing: number;
  /** Lower case alpha-2, for the flag. */
  code: string | null;
  sub: string | null;
}

/** What the plan needs from the outside: where countries are, and the words. The page supplies them. */
export interface ReachEnv {
  /** The country a point lies in, as a lower case alpha-2 code. */
  countryAt: (p: LonLat) => string | null;
  countryName: (code: string) => string;
  seaName: (id: SeaId) => string;
  /** "250 km from Lima", with the kilometres already rounded to tens. */
  away: (km: number, city: string) => string;
}

export interface ReachAirport {
  city: string;
  /** Alpha-2, any case. */
  country: string;
  lat: number;
  lon: number;
  size: string;
}

/** What the straight line works out to, for one trip. */
export interface ReachPlan {
  km: number;
  start: LonLat;
  /** Compass direction of the line, in degrees from north. */
  bearing: number;
  /** The line's length as an angle on the globe, in radians. */
  theta: number;
  /** The route, evenly spaced, and where each of its points lands on the straight line. */
  from: LonLat[];
  to: LonLat[];
  end: LonLat;
  startName: string | null;
  /** Where the line ends: a city, a country or a sea, and under it how far that is from a city people know. */
  endTitle: string;
  endSub: string | null;
  endCode: string | null;
  /** Well-known cities about as far from the start as the line is long, on the circle in their direction. */
  cities: ReachSpot[];
  /** Where the line ends first, then the cities: tapping one turns the line to it. */
  spots: ReachSpot[];
  /** Past half the earth round, the circle is everything: no circle, the line goes round instead. */
  everywhere: boolean;
  laps: number;
  /** Round the world: a dot runs the line, a little longer for more laps. */
  runSeconds: number;
  /** When the map gets to where the line ends (seconds into the story). */
  endAt: number;
  /** The whole story, the cities popping in one after the other at its end. */
  length: number;
}

interface Place {
  name: string;
  at: LonLat;
  country: string | null;
  known: boolean;
}

/** The plan for a route of km kilometres, or null without kilometres or a route to start from. */
export function makeReachPlan(km: number, raw: LonLat[], airports: ReachAirport[], env: ReachEnv): ReachPlan | null {
  if (!(km > 0) || raw.length === 0) return null;
  const start = raw[0]!;
  // The route at even steps along its own length, so each point lands an even step along the line.
  const cum = new Array<number>(raw.length).fill(0);
  for (let i = 1; i < raw.length; i++) cum[i] = cum[i - 1]! + angleDeg(raw[i - 1]!, raw[i]!);
  const total = cum[cum.length - 1]!;
  const n = 400;
  const from: LonLat[] = [];
  for (let k = 0; k < n; k++) {
    if (total <= 0 || raw.length < 2) {
      from.push(start);
      continue;
    }
    const at = (total * k) / (n - 1);
    let lo = 0;
    let hi = raw.length - 1;
    while (hi - lo > 1) {
      const mid = (lo + hi) >> 1;
      if (cum[mid]! <= at) lo = mid;
      else hi = mid;
    }
    const span = cum[hi]! - cum[lo]!;
    const t = span > 0 ? (at - cum[lo]!) / span : 0;
    from.push(lonLatOf(slerp(unit(raw[lo]!), unit(raw[hi]!), t)));
  }
  let far = start;
  for (const p of raw) if (angleDeg(start, p) > angleDeg(start, far)) far = p;
  const tripBearing = angleDeg(start, far) < 0.01 ? 90 : bearingTo(start, far);
  const theta = km / EARTH_KM;

  const nearestKnown = (p: LonLat): { city: KnownCity; km: number } => {
    let best = KNOWN[0]!;
    let bestAngle = Infinity;
    for (const c of KNOWN) {
      const a = angleDeg(p, c.at);
      if (a < bestAngle) {
        bestAngle = a;
        best = c;
      }
    }
    return { city: best, km: kmBetween(p, best.at) };
  };
  const startKnown = nearestKnown(start);
  let startName: string | null = startKnown.km < 50 ? startKnown.city.name : null;
  if (startName === null) {
    let near: ReachAirport | null = null;
    let nearKm = Infinity;
    for (const a of airports) {
      const d = kmBetween(start, [a.lon, a.lat]);
      if (d < nearKm) {
        nearKm = d;
        near = a;
      }
    }
    if (near && nearKm < 120) startName = near.city;
  }

  // The line ends at a real place (Mark: an ocean is no place): a city about as far away as the trip was long,
  // as close as can be to the way the trip went. Round the world, it is where the laps leave off.
  const lap = theta % (2 * Math.PI);
  const back = lap > Math.PI;
  const reachKm = (back ? 2 * Math.PI - lap : lap) * EARTH_KM;
  const tol = reachKm * 0.06 + 15;
  const known: Place[] = KNOWN.map((c) => ({ name: c.name, at: c.at, country: null, known: true }));
  const fields: Place[] = airports.map((a) => ({ name: a.city, at: [a.lon, a.lat] as LonLat, country: a.country, known: false }));
  const best = (list: Place[]): Place | null => {
    let pick: Place | null = null;
    let score = Infinity;
    for (const pl of list) {
      if (pl.name === startName) continue;
      const dist = kmBetween(start, pl.at);
      if (!(Math.abs(dist - reachKm) <= tol && dist > 0.5)) continue;
      const way = bearingTo(start, pl.at) + (back ? 180 : 0);
      const s = Math.abs(wrap180(way - tripBearing)) / 30 + Math.abs(dist - reachKm) / tol;
      if (s < score) {
        score = s;
        pick = pl;
      }
    }
    return pick;
  };
  // A city people know first, in whatever direction; only without one a big airport's town, then a smaller one.
  const target =
    best(known) ?? best((airports.filter((a) => a.size === 'L')).map((a) => ({ name: a.city, at: [a.lon, a.lat] as LonLat, country: a.country, known: false }))) ?? best(fields);
  const bearing = target ? bearingTo(start, target.at) + (back ? 180 : 0) : tripBearing;
  const to: LonLat[] = [];
  for (let k = 0; k < n; k++) to.push(destination(start, bearing, (theta * k) / (n - 1)));
  const end = destination(start, bearing, theta);
  const country = target?.country ? target.country.toLowerCase() : env.countryAt(target?.at ?? end);
  let title: string;
  let sub: string | null;
  if (target) {
    title = target.name;
    sub = country ? env.countryName(country) : null;
  } else {
    const { city, km: cityKm } = nearestKnown(end);
    if (cityKm < 60) {
      title = city.name;
      sub = country ? env.countryName(country) : null;
    } else if (country) {
      title = env.countryName(country);
      sub = env.away(groupKm(cityKm), city.name);
    } else {
      title = env.seaName(sea(end[0], end[1]));
      sub = env.away(groupKm(cityKm), city.name);
    }
  }

  // Cities close to the circle, spread round it: the nearest first, none in nearly the same direction.
  const cities: ReachSpot[] = [];
  if (theta < Math.PI) {
    const circleTol = km * 0.05 + 25;
    const near = KNOWN.map((c) => ({ c, d: kmBetween(start, c.at) }))
      .filter((e) => Math.abs(e.d - km) < circleTol && e.c.name !== startName && e.c.name !== title)
      .sort((a, b) => Math.abs(a.d - km) - Math.abs(b.d - km));
    const used = [bearing];
    for (const { c } of near) {
      if (cities.length >= 8) break;
      const b = bearingTo(start, c.at);
      if (used.some((u) => Math.abs(wrap180(u - b)) < 32)) continue;
      // On the circle itself, in the city's direction: a few per cent off, it read as a dot beside the line (Mark).
      const code = env.countryAt(c.at);
      cities.push({ name: c.name, at: destination(start, b, theta), bearing: b, code, sub: code ? env.countryName(code) : null });
      used.push(b);
    }
  }

  const everywhere = theta >= Math.PI;
  const laps = km / ROUND_KM;
  const runSeconds = Math.min(4, Math.max(1.5, laps * 1.2));
  const endAt = everywhere ? 1.95 + runSeconds : 3.45;
  return {
    km,
    start,
    bearing,
    theta,
    from,
    to,
    end,
    startName,
    endTitle: title,
    endSub: sub,
    endCode: country,
    cities,
    spots: [{ name: title, at: end, bearing, code: country, sub }, ...cities],
    everywhere,
    laps,
    runSeconds,
    endAt,
    length: endAt + 0.8 + 0.12 * cities.length,
  };
}

/* ---- Lines on the flat map ---- */

/** Map coordinates of a line, in pieces: x stays within reach of the middle copy, and the poles are left out. */
export function pieces(n: number, lon0: number, at: (i: number) => LonLat): number[][] {
  const out: number[][] = [];
  let cur: number[] = [];
  let x = 0;
  let prevLon = 0;
  let px = NaN;
  let py = NaN;
  const flush = () => {
    if (cur.length >= 4) out.push(cur);
    cur = [];
  };
  for (let i = 0; i < n; i++) {
    const p = at(i);
    x = i === 0 ? wrap180(p[0] - lon0) / 360 : x + wrap180(p[0] - prevLon) / 360;
    prevLon = p[0];
    const y = mercY(p[1]);
    if (Math.abs(y) > PEN_Y) {
      flush();
      px = NaN;
      continue;
    }
    if (x > 0.75 || x < -0.75) {
      // Past the edge of the map: carry on from the other side, the last point with it so nothing breaks.
      const shift = x > 0.75 ? -1 : 1;
      cur.push(x, y);
      flush();
      if (!Number.isNaN(px)) cur.push(px + shift, py);
      x += shift;
    }
    cur.push(x, y);
    px = x;
    py = y;
  }
  flush();
  return out;
}

export interface Box2 {
  x0: number;
  y0: number;
  x1: number;
  y1: number;
}

export function boundsOf(ps: number[][]): Box2 | null {
  let x0 = Infinity;
  let y0 = Infinity;
  let x1 = -Infinity;
  let y1 = -Infinity;
  for (const p of ps) {
    for (let i = 0; i < p.length / 2; i++) {
      const x = p[2 * i]!;
      const y = p[2 * i + 1]!;
      x0 = Math.min(x0, x);
      x1 = Math.max(x1, x);
      y0 = Math.min(y0, y);
      y1 = Math.max(y1, y);
    }
  }
  return x0 > x1 ? null : { x0, y0, x1, y1 };
}

/** The rim as one continuous ring (x unbroken), for the filled circle. */
export function rimRing(plan: ReachPlan, n: number): number[] {
  const out: number[] = [];
  let x = 0;
  let prev = 0;
  for (let k = 0; k <= n; k++) {
    const p = destination(plan.start, plan.bearing + (360 * k) / n, plan.theta);
    x = k === 0 ? wrap180(p[0] - plan.start[0]) / 360 : x + wrap180(p[0] - prev) / 360;
    prev = p[0];
    out.push(x, mercY(p[1]));
  }
  return out;
}

/** A filled area as closed sub-paths of flat x, y pairs; even-odd when it has a hole (more than half the earth). */
export interface FillShape {
  subpaths: number[][];
  evenOdd: boolean;
}

/** Everything the circle covers, as a shape in map coordinates, for the copy k worlds over. */
export function circleFill(plan: ReachPlan, ring: number[], k: number): FillShape {
  const deg = plan.theta / DEG;
  const capN = 90 - plan.start[1] < deg;
  const capS = 90 + plan.start[1] < deg;
  const n = ring.length / 2;
  const wraps = Math.abs(ring[2 * n - 2]! - ring[0]!) > 0.5;
  const ringPath = (pole: number | null): number[] => {
    const pts: number[] = [];
    for (let i = 0; i < n; i++) pts.push(ring[2 * i]! + k, ring[2 * i + 1]!);
    if (wraps && pole !== null) pts.push(ring[2 * n - 2]! + k, pole, ring[0]! + k, pole);
    return pts;
  };
  if (deg <= 90) return { subpaths: [ringPath(capN ? 3 : capS ? -3 : null)], evenOdd: false };
  // More than half the earth: all of it, less the cap round the far side.
  return {
    subpaths: [[k - 0.5, -3, k + 0.5, -3, k + 0.5, 3, k - 0.5, 3], ringPath(!capN ? 3 : !capS ? -3 : null)],
    evenOdd: true,
  };
}

/** Everything worked out once for a plan: the route and the circle in map coordinates, and what each camera shows. */
export interface ReachShapes {
  route: number[][];
  rimPieces: number[][];
  /** The filled circle for the copies one world left, here and one world right; null round the world. */
  fills: FillShape[] | null;
  wraps: boolean;
  before: Box2;
  after: Box2;
}

export function buildReachShapes(plan: ReachPlan): ReachShapes {
  const lon0 = plan.start[0];
  const route = pieces(plan.from.length, lon0, (i) => plan.from[i]!);
  const rim = plan.everywhere ? null : rimRing(plan, 360);
  const rimPieces = plan.everywhere ? [] : pieces(361, lon0, (k) => destination(plan.start, plan.bearing + k, plan.theta));
  const wraps = rim !== null && Math.abs(rim[rim.length - 2]! - rim[0]!) > 0.5;
  const before = boundsOf(route) ?? { x0: -0.01, y0: -0.01, x1: 0.01, y1: 0.01 };
  let after: Box2;
  if (plan.everywhere) {
    // Everything is in reach: as tall as the map, wide enough for where it starts and where it ends.
    const xe = wrap180(plan.end[0] - lon0) / 360;
    after = { x0: Math.min(0, xe) - 0.15, y0: -TOP_Y, x1: Math.max(0, xe) + 0.15, y1: TOP_Y };
  } else if (wraps || plan.theta > Math.PI / 2) {
    // Round a pole or more than half the earth: the whole width, as much height as the circle needs.
    let minY = Infinity;
    let maxY = -Infinity;
    for (const pc of rimPieces) {
      for (let i = 0; i < pc.length / 2; i++) {
        minY = Math.min(minY, pc[2 * i + 1]!);
        maxY = Math.max(maxY, pc[2 * i + 1]!);
      }
    }
    const deg = plan.theta / DEG;
    const north = 90 - plan.start[1] < deg;
    const south = 90 + plan.start[1] < deg;
    after = {
      x0: -0.5,
      y0: south || minY === Infinity ? -TOP_Y : minY,
      x1: 0.5,
      y1: north || maxY === -Infinity ? TOP_Y : maxY,
    };
  } else {
    after = boundsOf(rimPieces) ?? before;
  }
  const fills = rim ? [-1, 0, 1].map((k) => circleFill(plan, rim, k)) : null;
  return { route, rimPieces, fills, wraps, before, after };
}

/* ---- The flat world, as points ---- */

/**
 * One ring of land as flat map coordinates with the start's meridian in the middle, or null when it is no area.
 * Longitudes accumulate from step to step, so a ring over the antimeridian stays whole (the copies of the world
 * cover what sticks out).
 */
export function landRing(ring: LonLat[], lon0: number): number[] | null {
  const n = ring.length;
  if (n < 3) return null;
  let x = wrap180(ring[0]![0] - lon0) / 360;
  const x0 = x;
  const out: number[] = [x, mercY(ring[0]![1])];
  let meanLat = ring[0]![1];
  for (let i = 1; i < n; i++) {
    x += wrap180(ring[i]![0] - ring[i - 1]![0]) / 360;
    out.push(x, mercY(ring[i]![1]));
    meanLat += ring[i]![1];
  }
  // A ring all the way round (Antarctica) closes over its pole, not straight back across the map.
  if (Math.abs(x - x0) > 0.5) {
    const py = meanLat > 0 ? 3 : -3;
    out.push(x, py, x0, py);
  }
  // Moved by whole worlds so its middle is on this one: Eurasia started past the far edge from Reykjavik, sat a world
  // off and only showed with the next copy in view (Mark).
  let lo = Infinity;
  let hi = -Infinity;
  for (let i = 0; i < out.length; i += 2) {
    lo = Math.min(lo, out[i]!);
    hi = Math.max(hi, out[i]!);
  }
  const shift = -Math.round((lo + hi) / 2);
  if (shift !== 0) for (let i = 0; i < out.length; i += 2) out[i] = out[i]! + shift;
  return out;
}

/**
 * A border line as flat map coordinates, cut where it jumps over half the world (the edges two countries share
 * are short; a long jump is the seam of the map, not a border).
 */
export function borderLine(line: LonLat[], lon0: number): number[][] {
  const out: number[][] = [];
  let cur: number[] = [];
  let x = 0;
  for (let i = 0; i < line.length; i++) {
    const p = line[i]!;
    if (i > 0 && Math.abs(p[0] - line[i - 1]![0]) > 180) {
      if (cur.length >= 4) out.push(cur);
      cur = [];
    }
    if (cur.length === 0) x = wrap180(p[0] - lon0) / 360;
    else x += (p[0] - line[i - 1]![0]) / 360;
    cur.push(x, mercY(p[1]));
  }
  if (cur.length >= 4) out.push(cur);
  return out;
}

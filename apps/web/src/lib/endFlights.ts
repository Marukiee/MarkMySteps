/**
 * Angle between two [lng, lat] points in degrees, along a great circle (the
 * same as the globe's own distance).
 */
function angle(a: [number, number], b: [number, number]): number {
  const toRad = Math.PI / 180;
  const dLat = (b[1] - a[1]) * toRad;
  const dLon = (b[0] - a[0]) * toRad;
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(a[1] * toRad) * Math.cos(b[1] * toRad) * Math.sin(dLon / 2) ** 2;
  return (2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h))) / toRad;
}

/** Within this of where a journey starts or stops (about 120 km, as on the server), a planned flight lands or leaves there. */
const END_FLIGHT_DEG = 1.08;

export type JourneyPart = { flight: boolean; points: [number, number][] };

/**
 * The server's order, with a planned flight it left out put at the end it
 * belongs to, as the server does now too: one that leaves where the journey
 * stops on the ground is the way home, one that lands where it starts on the
 * ground the way out. A recording switched off at the gate had no flight home,
 * so the plane never flew back after the last stop.
 */
export function withEndFlights(journey: JourneyPart[], flights: [number, number][][] | null): JourneyPart[] {
  const head = journey[0];
  const tail = journey[journey.length - 1];
  const first = head?.points[0];
  const last = tail?.points[tail.points.length - 1];
  if (!head || !tail || !first || !last) return journey;
  const known = journey.filter((p) => p.flight && p.points.length >= 2);
  const before: JourneyPart[] = [];
  const after: JourneyPart[] = [];
  for (const f of flights ?? []) {
    if (f.length < 2) continue;
    const a = f[0]!;
    const b = f[f.length - 1]!;
    if (known.some((p) => angle(p.points[0]!, a) < 0.1 && angle(p.points[p.points.length - 1]!, b) < 0.1)) continue;
    // A flight between the two ends (recorded from arrival, driven home) goes
    // to the end it is nearest.
    const toEnd = tail.flight ? Infinity : angle(a, last);
    const toStart = head.flight ? Infinity : angle(b, first);
    if (toEnd < END_FLIGHT_DEG && toEnd <= toStart) after.push({ flight: true, points: f });
    else if (toStart < END_FLIGHT_DEG) before.push({ flight: true, points: f });
  }
  return [...before, ...journey, ...after];
}

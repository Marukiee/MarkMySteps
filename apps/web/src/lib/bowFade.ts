/**
 * How much of a flight bow shows at a point `k` times as far from the globe's
 * middle as the ground, with `near` the way it faces (1 straight at us, 0 on
 * the horizon, below 0 past it): whole on our side, fading slowly over the
 * horizon, and nothing from where the globe is in front of it. The higher the
 * bow, the further past the horizon that is, but never further than a short
 * way. The same on Android (BowFade.kt) and iOS (GlobeTour.swift).
 */
export function bowShow(near: number, k: number): number {
  // Well before the globe really covers it, so coming down to land past the
  // horizon is a slow fade as well.
  const gone = -0.18 * Math.min(1, (k - 1) / 0.1);
  const t = Math.min(1, Math.max(0, (near - gone) / 0.36));
  return t * t * (3 - 2 * t);
}

/** In how many steps a bow fades. */
export const BOW_LEVELS = 10;

/**
 * The dashes of a bow that goes over the horizon, `dash` long and one every
 * `step`, laid out one by one from where the flight leaves. `add` gets how much
 * of each shows (1 is hardly there, BOW_LEVELS is whole) and its two ends; what
 * is behind the globe is left out.
 */
export function fadingDashes(
  points: { x: number; y: number; show: number }[],
  dash: number,
  step: number,
  add: (level: number, x1: number, y1: number, x2: number, y2: number) => void,
): void {
  let gone = 0;
  let next = 0;
  for (let i = 1; i < points.length; i++) {
    const a = points[i - 1]!;
    const b = points[i]!;
    const len = Math.hypot(b.x - a.x, b.y - a.y);
    if (len <= 0) continue;
    const ux = (b.x - a.x) / len;
    const uy = (b.y - a.y) / len;
    while (next < gone + len) {
      const d = next - gone;
      const level = Math.round((a.show + (b.show - a.show) * (d / len)) * BOW_LEVELS);
      if (level > 0) add(level, a.x + ux * d, a.y + uy * d, a.x + ux * (d + dash), a.y + uy * (d + dash));
      next += step;
    }
    gone += len;
  }
}

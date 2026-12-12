/**
 * Which side of its dot the name card goes, so it hides as little as possible of the trip's own lines.
 *
 * `runs` are the trip's lines on screen (flight bows, route), each a list of [x, y]. The card is a `reach` wide,
 * 2 * `halfH` tall box that starts `gap` from the dot on one side; the side with less line under that box wins
 * (-1 left, 1 right). 0 when nothing is near or the two are about equal: the caller's own rule decides then.
 */
export function pickCardSide(
  runs: [number, number][][],
  dot: [number, number],
  gap: number,
  reach: number,
  halfH: number,
): -1 | 0 | 1 {
  const step = Math.max(1, reach / 60);
  let left = 0;
  let right = 0;
  for (const run of runs) {
    for (let i = 1; i < run.length; i++) {
      const [x0, y0] = run[i - 1]!;
      const [x1, y1] = run[i]!;
      const len = Math.hypot(x1 - x0, y1 - y0);
      const n = Math.max(1, Math.ceil(len / step));
      const piece = len / n;
      for (let k = 0; k < n; k++) {
        const t = (k + 0.5) / n;
        const x = x0 + (x1 - x0) * t - dot[0];
        const y = y0 + (y1 - y0) * t - dot[1];
        if (Math.abs(y) > halfH) continue;
        if (x >= gap && x <= gap + reach) right += piece;
        else if (-x >= gap && -x <= gap + reach) left += piece;
      }
    }
  }
  // About equal (or both clear): not worth moving the card for.
  if (Math.abs(left - right) <= reach * 0.05) return 0;
  return left < right ? -1 : 1;
}

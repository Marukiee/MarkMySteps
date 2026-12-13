import { describe, expect, it } from 'vitest';
import { groundKm, isFlown } from './groundKm';

const AMS: [number, number] = [4.76, 52.31];
const KEF: [number, number] = [-22.6, 63.98];
const REYKJAVIK: [number, number] = [-21.94, 64.15];
const VIK: [number, number] = [-19.0, 63.42];
const H = 3_600_000;

describe('isFlown', () => {
  it('keeps a short step and a long slow drive', () => {
    expect(isFlown(AMS, [4.9, 52.37], 60, [])).toBe(false);
    expect(isFlown([4.9, 52.37], [9.99, 53.55], 4 * 3600, [])).toBe(false);
  });

  it('drops a fast jump, a huge jump and a planned flight', () => {
    expect(isFlown(AMS, REYKJAVIK, 5 * 3600, [])).toBe(true);
    expect(isFlown([4.9, 52.37], [16.37, 48.21], 30 * 3600, [])).toBe(true);
    // Tracking off overnight: slow, but the plan flew it.
    expect(isFlown(REYKJAVIK, [-0.45, 51.47], 20 * 3600, [[[-0.45, 51.47], KEF]])).toBe(true);
  });
});

describe('groundKm', () => {
  it('counts the drive, not the flights there and back', () => {
    const fixes = [
      { at: 0, c: AMS },
      { at: 5 * H, c: KEF },
      { at: 6 * H, c: REYKJAVIK },
      { at: 30 * H, c: VIK },
      { at: 60 * H, c: KEF },
      { at: 66 * H, c: AMS },
    ];
    const km = groundKm(fixes, []);
    // Keflavik to Reykjavik, on to Vik and back to Keflavik: about 39 + 166 + 189 km.
    expect(km).toBeGreaterThan(380);
    expect(km).toBeLessThan(410);
  });
});

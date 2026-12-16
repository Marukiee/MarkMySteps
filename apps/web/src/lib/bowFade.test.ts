import { describe, expect, it } from 'vitest';
import { BOW_LEVELS, bowShow, fadingDashes } from './bowFade';

describe('bowShow', () => {
  it('is whole on our side and half gone on the horizon', () => {
    for (const k of [1, 1.1, 1.22]) expect(bowShow(0.5, k)).toBe(1);
    expect(bowShow(0, 1.22)).toBeCloseTo(0.5, 1);
  });

  it('shows nothing behind the globe', () => {
    for (const k of [1, 1.02, 1.1, 1.22]) {
      for (let near = -0.01; near >= -1; near -= 0.01) {
        if (Math.sqrt(Math.max(0, 1 - near * near)) * k <= 1) expect(bowShow(near, k)).toBeCloseTo(0, 9);
      }
    }
    expect(bowShow(-0.18, 1.22)).toBe(0);
  });
});

describe('fadingDashes', () => {
  it('keeps the dashes at their distance and stops behind the globe', () => {
    const starts: number[] = [];
    const levels: number[] = [];
    const points = [
      { x: 0, y: 0, show: 1 },
      { x: 50, y: 0, show: 1 },
      { x: 80, y: 0, show: 0 },
      { x: 100, y: 0, show: 0 },
    ];
    fadingDashes(points, 2, 7, (level, x1) => {
      starts.push(x1);
      levels.push(level);
    });
    expect(starts[0]).toBe(0);
    for (let i = 1; i < starts.length; i++) expect(starts[i]! - starts[i - 1]!).toBeCloseTo(7, 6);
    expect(starts.at(-1)!).toBeLessThan(80);
    expect(levels[0]).toBe(BOW_LEVELS);
  });
});

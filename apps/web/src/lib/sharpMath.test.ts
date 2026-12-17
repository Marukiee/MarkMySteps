import { describe, expect, it } from 'vitest';
import { covers, deepest, finest, inView, sample, withMargin } from './sharpMath';

const screen = { width: 1000, height: 800 };

describe('the piece of a photo to read when zoomed in', () => {
  it('is the part inside the window', () => {
    expect(inView({ left: 100, top: 100, width: 800, height: 600 }, screen)).toEqual({ x: 0, y: 0, w: 1, h: 1 });
    expect(inView({ left: -1500, top: -1200, width: 4000, height: 3200 }, screen)).toEqual({ x: 0.375, y: 0.375, w: 0.25, h: 0.25 });
    expect(inView({ left: 1200, top: 0, width: 800, height: 600 }, screen)).toBeNull();
  });

  it('has a margin that stays inside the photo', () => {
    const part = { x: 0, y: 0.4, w: 0.5, h: 0.6 };
    const wide = withMargin(part);
    expect(wide.x).toBe(0);
    expect(wide.y + wide.h).toBeCloseTo(1, 6);
    expect(covers(wide, part)).toBe(true);
    expect(covers(part, wide)).toBe(false);
  });

  it('has at least one pixel of the file for each on screen', () => {
    expect([0.5, 1.9, 2, 3.9, 4, 100].map((r) => sample(r))).toEqual([1, 1, 2, 2, 4, 8]);
    expect(sample(1, 30_000_000)).toBe(2);
    expect(sample(1, 0, 2)).toBe(2);
  });

  it('never unpacks 100 megapixels on a phone', () => {
    const photo = 11648 * 8736;
    expect([finest(photo, false), finest(photo, true), finest(8192 * 6144, true), finest(4000 * 3000, true)]).toEqual([1, 2, 1, 1]);
  });

  it('goes deeper the more pixels there are', () => {
    expect([deepest(3000, 1080), deepest(10800, 1080), deepest(40000, 1080), deepest(100, 0)]).toEqual([6, 20, 24, 6]);
  });
});

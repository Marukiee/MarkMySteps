import { describe, expect, it } from 'vitest';
import { pickCardSide } from './cardSide';

const dot: [number, number] = [200, 100];
const pick = (...runs: [number, number][][]) => pickCardSide(runs, dot, 15, 150, 20);

describe('pickCardSide', () => {
  it('goes right when the flight comes in from the west', () => {
    expect(pick([[0, 100], [200, 100]])).toBe(1);
  });
  it('goes left when the route leaves to the east', () => {
    expect(pick([[200, 100], [380, 105]])).toBe(-1);
  });
  it('ignores lines above or below the card', () => {
    expect(pick([[0, 20], [200, 20]], [[200, 190], [400, 190]])).toBe(0);
  });
  it('gives no answer with nothing near', () => {
    expect(pick()).toBe(0);
    expect(pick([[600, 600], [700, 650]])).toBe(0);
  });
  it('counts length on both sides', () => {
    expect(pick([[0, 100], [200, 100]], [[200, 100], [240, 100]])).toBe(1);
    expect(pick([[0, 100], [200, 100]], [[200, 100], [400, 100]])).toBe(0);
  });
});

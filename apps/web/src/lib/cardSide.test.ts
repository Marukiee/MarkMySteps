import { describe, expect, it } from 'vitest';
import { cardShift, cardTurn, pickCardSide } from './cardSide';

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

describe('cardShift', () => {
  // A box of 400, so 200 either way, 16 of it margin: nothing further than 184 from the middle.
  const shift = (dotOff: number, lo: number, hi: number, cardLo: number, cardHi: number) =>
    cardShift(dotOff, lo, hi, cardLo, cardHi, 184);

  it('puts a route with room for its card in the middle', () => {
    expect(shift(-20, 0, 40, -115, -15)).toBe(0);
    expect(shift(0, 0, 40, -115, -15)).toBe(20);
  });
  it('gives a long card only the room it needs', () => {
    expect(shift(-20, 0, 40, -215, -15)).toBe(-51);
    expect(shift(20, -40, 0, 15, 215)).toBe(51);
  });
  it('lets the two share the middle with no room for both', () => {
    const s = shift(-150, 0, 300, -115, -15);
    expect((-150 - 115 - s + (-150 + 300 - s)) / 2).toBeCloseTo(0);
  });
});

describe('cardTurn', () => {
  it('puts the dot where the shift says', () => {
    for (const lat of [0, 41, 62])
      for (const dotOff of [-150, 0, 90])
        for (const shift of [-120, 0, 60]) {
          const reach = 1000 * Math.cos((lat * Math.PI) / 180);
          const after = (Math.asin(dotOff / reach) * 180) / Math.PI - cardTurn(dotOff, shift, lat, 1000);
          expect(reach * Math.sin((after * Math.PI) / 180)).toBeCloseTo(dotOff - shift, 1);
        }
  });
});

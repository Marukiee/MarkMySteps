import { describe, expect, it } from 'vitest';
import { withEndFlights } from './endFlights';

// Airports and cities by their public coordinates, [lng, lat].
const AMS: [number, number] = [4.76, 52.31];
const LIS: [number, number] = [-9.13, 38.77];
const LISBON: [number, number] = [-9.14, 38.72];
const MADRID: [number, number] = [-3.7, 40.42];
const MAD: [number, number] = [-3.57, 40.49];

describe('withEndFlights', () => {
  it('flies home from where the recording stops', () => {
    const out = [AMS, LIS];
    const home = [MAD, AMS];
    const legs = withEndFlights([{ flight: true, points: out }, { flight: false, points: [LIS, LISBON, MADRID, MAD] }], [out, home]);
    expect(legs.map((l) => l.flight)).toEqual([true, false, true]);
    expect(legs[2]!.points).toBe(home);
  });

  it('flies out before a recording that starts on arrival', () => {
    const out = [AMS, LIS];
    const home = [LIS, AMS];
    const legs = withEndFlights([{ flight: false, points: [LIS, LISBON, LIS] }], [out, home]);
    expect(legs.map((l) => l.flight)).toEqual([true, false, true]);
    expect(legs[0]!.points).toBe(out);
    expect(legs[2]!.points).toBe(home);
  });

  it('puts the flight out first when the recording starts on arrival and drives home', () => {
    const HOME: [number, number] = [4.9, 52.37];
    const out = [AMS, LIS];
    const legs = withEndFlights([{ flight: false, points: [LIS, LISBON, MADRID, HOME] }], [out]);
    expect(legs.map((l) => l.flight)).toEqual([true, false]);
    expect(legs[0]!.points).toBe(out);
  });

  it('leaves a journey that already flies both ways', () => {
    const out = [AMS, LIS];
    const home = [MAD, AMS];
    const journey = [{ flight: true, points: out }, { flight: false, points: [LIS, MADRID, MAD] }, { flight: true, points: home }];
    expect(withEndFlights(journey, [out, home])).toEqual(journey);
  });
});

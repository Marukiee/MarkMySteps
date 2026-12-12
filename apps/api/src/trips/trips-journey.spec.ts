import { trackedJourney } from './trips.service';

// Airports and cities by their public coordinates, [lng, lat].
const AMS: [number, number] = [4.76, 52.31];
const LIS: [number, number] = [-9.13, 38.77];
const LISBON: [number, number] = [-9.14, 38.72];
const PORTO: [number, number] = [-8.61, 41.15];
const MAD: [number, number] = [-3.57, 40.49];
const MADRID: [number, number] = [-3.7, 40.42];

describe('trackedJourney', () => {
  it('flies home from where the recording stops at the airport', () => {
    // The phone was on at Schiphol, flew out (a gap), drove, and was switched off at the gate in Madrid.
    const line: [number, number][] = [AMS, LIS, LISBON, PORTO, MADRID, MAD];
    const out = [AMS, LIS];
    const home = [MAD, AMS];
    const journey = trackedJourney(line, [out, home]);
    expect(journey.map((l) => l.flight)).toEqual([true, false, true]);
    expect(journey[0]!.points).toBe(out);
    expect(journey[2]!.points).toBe(home);
  });

  it('flies out before a recording that starts on arrival, and home after it', () => {
    const line: [number, number][] = [LIS, LISBON, PORTO, LISBON, LIS];
    const out = [AMS, LIS];
    const home = [LIS, AMS];
    const journey = trackedJourney(line, [out, home]);
    expect(journey.map((l) => l.flight)).toEqual([true, false, true]);
    expect(journey[0]!.points).toBe(out);
    expect(journey[2]!.points).toBe(home);
  });

  it('puts the flight out first when the recording starts on arrival and drives home', () => {
    const HOME: [number, number] = [4.9, 52.37];
    // Driven back over land: Burgos, Bordeaux, Paris, Brussels.
    const line: [number, number][] = [LIS, LISBON, PORTO, MADRID, [-3.7, 42.34], [-0.58, 44.84], [2.35, 48.86], [4.35, 50.85], HOME];
    const out = [AMS, LIS];
    const journey = trackedJourney(line, [out]);
    expect(journey.map((l) => l.flight)).toEqual([true, false]);
    expect(journey[0]!.points).toBe(out);
  });

  it('adds nothing at an end that already is a flight', () => {
    // Recorded straight through both flights: both gaps are filled, nothing is left to add.
    const line: [number, number][] = [AMS, LIS, LISBON, PORTO, MAD, AMS];
    const out = [AMS, LIS];
    const home = [MAD, AMS];
    const journey = trackedJourney(line, [out, home]);
    expect(journey.map((l) => l.flight)).toEqual([true, false, true]);
  });
});

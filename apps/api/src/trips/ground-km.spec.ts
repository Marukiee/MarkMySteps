import { groundKm, type Hop, isFlown, trackedLine, travellerKm } from './ground-km';

const AMS: [number, number] = [4.76, 52.31];
const KEF: [number, number] = [-22.6, 63.98];
const REYKJAVIK: [number, number] = [-21.94, 64.15];
const HOUR = 3600;

function hop(km: number, hours: number, a: [number, number], b: [number, number]): Hop {
  return [km * 1000, hours * HOUR, a[0], a[1], b[0], b[1]];
}

describe('isFlown', () => {
  it('keeps a short step, however fast', () => {
    expect(isFlown(hop(90, 0.1, AMS, AMS), [])).toBe(false);
  });

  it('drops a long step faster than any car', () => {
    // Tracking on at Schiphol, the next fix in Reykjavik five hours later.
    expect(isFlown(hop(2010, 5, AMS, REYKJAVIK), [])).toBe(true);
  });

  it('keeps a long drive without fixes', () => {
    // The phone off between Amsterdam and Hamburg: 4 hours for 370 km.
    expect(isFlown(hop(370, 4, [4.9, 52.37], [9.99, 53.55]), [])).toBe(false);
  });

  it('drops a slow step where a planned flight went', () => {
    // Tracking off overnight: 20 hours between Schiphol and Reykjavik.
    expect(isFlown(hop(2010, 20, AMS, REYKJAVIK), [[AMS, KEF]])).toBe(true);
    // The flight home, the other way round.
    expect(isFlown(hop(480, 20, REYKJAVIK, AMS), [[AMS, KEF]])).toBe(true);
  });

  it('drops a step longer than any ground hop', () => {
    expect(isFlown(hop(900, 30, [4.9, 52.37], [16.37, 48.21]), [])).toBe(true);
  });

  it('drops a step that took no time', () => {
    expect(isFlown(hop(300, 0, AMS, [9.99, 53.55]), [])).toBe(true);
  });
});

describe('groundKm', () => {
  it('leaves the flights out of the line', () => {
    const line = { meters: (2010 + 1400 + 2010) * 1000, hops: [hop(2010, 5, AMS, REYKJAVIK), hop(2010, 6, REYKJAVIK, AMS)] };
    expect(Math.round(groundKm(line, []))).toBe(1400);
  });

  it('takes the traveller who covered the most ground', () => {
    const flew = { meters: 2500 * 1000, hops: [hop(2010, 5, AMS, REYKJAVIK)] };
    const drove = { meters: 900 * 1000, hops: [] };
    expect(Math.round(travellerKm([flew, drove], []))).toBe(900);
  });
});

describe('trackedLine', () => {
  it('reads hops handed over as text', () => {
    const row = { tripId: 't', userId: 'u', meters: 5, hops: '[[200000, 3600, 1, 2, 3, 4]]' };
    expect(trackedLine(row).hops).toEqual([[200000, 3600, 1, 2, 3, 4]]);
  });
});

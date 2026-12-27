import { Fix, flownFixes } from './flown-fixes';
import type { PlanFlight } from './trip-schedule';

const EIN: [number, number] = [5.3745, 51.4501];
const EVN: [number, number] = [44.3959, 40.1473];
const AMS: [number, number] = [4.7639, 52.3086];
const LHR: [number, number] = [-0.4614, 51.4706];

const flight = (from: [number, number], to: [number, number], day: string): PlanFlight => ({
  day,
  stopId: 's',
  from: { name: null, airport: null, countryCode: null },
  to: { name: null, airport: null, countryCode: null },
  path: [from, to],
});
const fix = (id: string, time: string, at: [number, number], drawn = false): Fix => ({ id, t: Date.parse(time), at, drawn });
/** A point a part of the way along, straight over the map: close enough to the route. */
const along = (a: [number, number], b: [number, number], part: number): [number, number] => [
  a[0] + (b[0] - a[0]) * part,
  a[1] + (b[1] - a[1]) * part,
];

const OUT = flight(EIN, EVN, '2026-12-16');
const HOME = flight(EVN, EIN, '2026-12-23');
const home = fix('home', '2026-12-16T15:00:00Z', [5.48, 51.44]);
const gate = fix('gate', '2026-12-16T17:30:00Z', EIN);
const arrived = fix('arrived', '2026-12-17T00:10:00Z', EVN);
const city = fix('city', '2026-12-17T01:30:00Z', [44.5126, 40.1777]);

describe('flownFixes', () => {
  it('leaves out one fix between take-off and landing', () => {
    const over = fix('over', '2026-12-16T21:00:00Z', along(EIN, EVN, 0.4));
    expect([...flownFixes([home, gate, over, arrived, city], [OUT, HOME])]).toEqual(['over']);
  });

  it('leaves out a fix just after take-off and one on the way down', () => {
    const climb = fix('climb', '2026-12-16T19:15:00Z', along(EIN, EVN, 0.025));
    const descent = fix('descent', '2026-12-16T23:40:00Z', along(EIN, EVN, 0.975));
    expect([...flownFixes([gate, climb, descent, arrived], [OUT])].sort()).toEqual(['climb', 'descent']);
  });

  it('leaves out a fix made while still flying, before anything says it landed', () => {
    const over = fix('over', '2026-12-16T20:00:00Z', along(EIN, EVN, 0.25));
    expect([...flownFixes([home, gate, over], [OUT])]).toEqual(['over']);
  });

  it('keeps the first fix far from the airport when the phone came on the next day', () => {
    const over = fix('over', '2026-12-16T21:00:00Z', along(EIN, EVN, 0.4));
    const later = fix('later', '2026-12-17T14:00:00Z', [43.84, 40.79]);
    const south = fix('south', '2026-12-17T16:00:00Z', [46.1, 39.5]);
    expect([...flownFixes([gate, over, later, south], [OUT])]).toEqual(['over']);
  });

  it('leaves out what was recorded on board when tracking only started there', () => {
    const over = fix('over', '2026-12-16T22:00:00Z', along(EIN, EVN, 0.6));
    expect([...flownFixes([over, arrived, city], [OUT])]).toEqual(['over']);
  });

  it('takes the flight home apart from the way out', () => {
    const last = fix('last', '2026-12-23T08:00:00Z', EVN);
    const back = fix('back', '2026-12-23T12:00:00Z', along(EVN, EIN, 0.5));
    const landed = fix('landed', '2026-12-23T14:30:00Z', EIN);
    expect([...flownFixes([gate, arrived, city, last, back, landed], [OUT, HOME])]).toEqual(['back']);
  });

  it('leaves out the whole flight when the phone hands over the airport it left once more, in the air and at home', () => {
    const way = [0.02, 0.2, 0.45, 0.6, 0.8, 0.9].map((part, i) => fix(`air${i}`, `2026-12-23T${11 + Math.floor(i / 2)}:${i % 2 ? '45' : '15'}:00Z`, along(EVN, EIN, part)));
    const fixes = [
      fix('last', '2026-12-23T10:35:00Z', EVN),
      ...way,
      fix('old1', '2026-12-23T13:48:00Z', EVN),
      fix('air6', '2026-12-23T13:54:00Z', along(EVN, EIN, 0.93)),
      fix('landed', '2026-12-23T14:25:00Z', EIN),
      fix('old2', '2026-12-23T14:28:00Z', EVN),
      fix('belt', '2026-12-23T14:30:00Z', EIN),
      fix('home2', '2026-12-23T15:30:00Z', [5.48, 51.44]),
    ];
    expect([...flownFixes(fixes, [OUT, HOME])].sort()).toEqual([...way.map((f) => f.id), 'air6', 'old1', 'old2'].sort());
  });

  it('leaves out a few old places in a row, and keeps one drawn by hand', () => {
    const over = fix('over', '2026-12-23T12:00:00Z', along(EVN, EIN, 0.6));
    const next = fix('next', '2026-12-23T12:20:00Z', along(EVN, EIN, 0.7));
    const old = [1, 2, 3].map((n) => fix(`old${n}`, `2026-12-23T12:0${n}:00Z`, EVN));
    const landed = fix('landed', '2026-12-23T14:30:00Z', EIN);
    const last = fix('last', '2026-12-23T08:30:00Z', EVN);
    expect([...flownFixes([last, over, ...old, next, landed], [HOME])].sort()).toEqual(['next', 'old1', 'old2', 'old3', 'over']);
    const drawn = { ...old[0]!, drawn: true };
    expect(flownFixes([last, over, drawn, next, landed], [HOME]).has('old1')).toBe(false);
  });

  it('keeps the first place after a flight the phone slept through', () => {
    expect(flownFixes([home, gate, arrived, city], [OUT]).size).toBe(0);
  });

  it('keeps everything without a flight in the plan', () => {
    const over = fix('over', '2026-12-16T21:00:00Z', along(EIN, EVN, 0.4));
    expect(flownFixes([gate, over, arrived], []).size).toBe(0);
  });

  it('keeps a point drawn by hand', () => {
    const drawn = fix('drawn', '2026-12-16T21:00:00Z', along(EIN, EVN, 0.4), true);
    expect(flownFixes([gate, drawn, arrived], [OUT]).size).toBe(0);
  });

  it('keeps a drive that the plan still calls a flight', () => {
    const start = Date.parse('2026-12-16T08:00:00Z');
    const drive = Array.from({ length: 12 }, (_, i) => ({ id: `d${i}`, t: start + i * 40 * 60_000, at: along(AMS, LHR, i / 11) }));
    expect(flownFixes(drive, [flight(AMS, LHR, '2026-12-16')]).size).toBe(0);
  });

  it('keeps driving on the day of a flight that has not left', () => {
    const around = [
      fix('a', '2026-12-16T09:00:00Z', EIN),
      fix('b', '2026-12-16T10:00:00Z', [6.17, 51.37]),
      fix('c', '2026-12-16T11:00:00Z', [7.1, 51.2]),
      fix('d', '2026-12-16T12:00:00Z', [8.2, 50.9]),
    ];
    expect(flownFixes(around, [OUT]).size).toBe(0);
  });

  it('handles there and back on one day', () => {
    const there = flight(AMS, LHR, '2026-12-16');
    const back = flight(LHR, AMS, '2026-12-16');
    const fixes = [
      fix('1', '2026-12-16T06:00:00Z', AMS),
      fix('2', '2026-12-16T07:20:00Z', along(AMS, LHR, 0.5)),
      fix('3', '2026-12-16T07:55:00Z', LHR),
      fix('4', '2026-12-16T12:00:00Z', [-0.12, 51.5]),
      fix('5', '2026-12-16T18:00:00Z', LHR),
      fix('6', '2026-12-16T19:30:00Z', along(LHR, AMS, 0.5)),
      fix('7', '2026-12-16T20:05:00Z', AMS),
    ];
    expect([...flownFixes(fixes, [there, back])].sort()).toEqual(['2', '6']);
  });
});

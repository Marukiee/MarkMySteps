import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { daysUntil, endOfLastDay, localToday, startOfFirstDay } from './tripDays';

// A traveller on the US west coast: the UTC day there turns at 16:00 or 17:00.
describe('trip days on the calendar where you are', () => {
  let before: string | undefined;
  beforeEach(() => {
    before = process.env.TZ;
    process.env.TZ = 'America/Los_Angeles';
  });
  afterEach(() => {
    process.env.TZ = before;
  });

  it('today is the local day, also in the evening when UTC is already tomorrow', () => {
    // 20:00 on 10 June in Los Angeles is 03:00 on 11 June UTC.
    expect(localToday(new Date('2026-06-11T03:00:00Z'))).toBe('2026-06-10');
  });

  it("the last day ends at local midnight, so tracking runs to the end of that day", () => {
    const end = endOfLastDay('2026-06-10');
    // Still on the trip at 20:00 local on the last day...
    expect(new Date('2026-06-11T03:00:00Z').getTime()).toBeLessThan(end);
    // ...and past it at 00:30 local the next day.
    expect(new Date('2026-06-11T07:30:00Z').getTime()).toBeGreaterThan(end);
  });

  it('the first day starts at local midnight', () => {
    expect(startOfFirstDay('2026-06-01')).toBe(new Date('2026-06-01T07:00:00Z').getTime());
  });

  it('counts whole local days to the start', () => {
    expect(daysUntil('2026-06-12', new Date('2026-06-11T03:00:00Z'))).toBe(2);
    expect(daysUntil('2026-06-10', new Date('2026-06-11T03:00:00Z'))).toBe(0);
    expect(daysUntil('2026-06-09', new Date('2026-06-11T03:00:00Z'))).toBeNull();
  });
});

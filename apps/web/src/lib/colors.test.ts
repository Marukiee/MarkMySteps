import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('../i18n', () => ({
  t: (_key: string, v: { from: string; to: string }) => `${v.from} - ${v.to}`,
  intlLocale: () => 'nl-NL',
}));
import { formatDate, formatDateRange, formatDates, formatDay } from './colors';

// West of Greenwich a trip date ("2026-06-15", or midnight UTC from a DATE
// column) used to be read as the evening before.
describe('trip dates west of Greenwich', () => {
  let before: string | undefined;
  beforeEach(() => {
    before = process.env.TZ;
    process.env.TZ = 'America/Los_Angeles';
  });
  afterEach(() => {
    process.env.TZ = before;
  });

  it('formatDate keeps the day of a date-only value', () => {
    expect(formatDate('2026-06-15')).toMatch(/15/);
  });

  it('formatDate keeps the day of a midnight-UTC value', () => {
    expect(formatDate('2026-06-15T00:00:00.000Z')).toMatch(/15/);
  });

  it('formatDay keeps the day', () => {
    expect(formatDay('2026-06-15')).toMatch(/15/);
  });

  it('formatDateRange keeps both days and the month', () => {
    const text = formatDateRange('2026-07-01', '2026-07-09');
    expect(text).toMatch(/\b1\b/);
    expect(text).toMatch(/\b9\b/);
    expect(text).not.toMatch(/30/);
  });

  it('formatDateRange shows one date for a one-day range', () => {
    const text = formatDateRange('2026-02-06', '2026-02-06');
    expect(text).not.toMatch(/t\/m/);
    expect(text).toMatch(/2026/);
    expect(formatDateRange('2026-02-06', '2026-02-06', false)).not.toMatch(/2026|t\/m/);
  });

  it('formatDateRange can leave the year out within one year', () => {
    expect(formatDateRange('2027-04-03', '2027-04-07', false)).not.toMatch(/2027/);
    expect(formatDateRange('2026-12-30', '2027-01-02', false)).toMatch(/2027/);
  });
});

describe('formatDates', () => {
  it('gives one date for a trip of one day', () => {
    expect(formatDates('2026-02-06', '2026-02-06')).toBe(formatDate('2026-02-06'));
  });
  it('gives both dates for a longer trip', () => {
    expect(formatDates('2026-02-06', '2026-02-09')).toBe(`${formatDate('2026-02-06')} - ${formatDate('2026-02-09')}`);
  });
});

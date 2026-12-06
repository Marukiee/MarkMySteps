/**
 * A trip's days on the calendar of the place you are, not UTC days.
 *
 * Trip dates are calendar days ('YYYY-MM-DD'). Read as UTC moments, tracking
 * stopped at 16:00 on the last day on the US west coast and ran on until 10:00
 * the next day in Australia, and a trip ending today moved to "past" in the
 * afternoon. These read them on this device's own calendar.
 */

function parts(day: string): [number, number, number] {
  const [y, m, d] = day.slice(0, 10).split('-').map(Number);
  return [y ?? 1970, (m ?? 1) - 1, d ?? 1];
}

/** Today as 'YYYY-MM-DD' where you are. */
export function localToday(now = new Date()): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
}

/** The moment the first day starts where you are. */
export function startOfFirstDay(startDate: string): number {
  const [y, m, d] = parts(startDate);
  return new Date(y, m, d).getTime();
}

/** The moment the last day ends where you are: midnight after it. */
export function endOfLastDay(endDate: string): number {
  const [y, m, d] = parts(endDate);
  return new Date(y, m, d + 1).getTime();
}

/** Whole days from today to the start, on the local calendar; null once it has started. */
export function daysUntil(startDate: string, now = new Date()): number | null {
  const [y, m, d] = parts(startDate);
  const start = Date.UTC(y, m, d);
  const today = Date.UTC(now.getFullYear(), now.getMonth(), now.getDate());
  const diff = Math.round((start - today) / 86_400_000);
  return diff < 0 ? null : diff;
}

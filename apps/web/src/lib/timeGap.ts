/**
 * How much later it is there than here, as "+3" or "-1", for beside the clock of another place. Null when both clocks
 * say the same. A place that is not a whole number of hours away reads as hours and minutes: "+4:30".
 */
export function timeGap(thereSeconds: number, hereMinutes: number): { text: string; one: boolean } | null {
  const gap = Math.round(thereSeconds / 60) - hereMinutes;
  if (gap === 0) return null;
  const size = Math.abs(gap);
  const rest = size % 60;
  const text = `${gap > 0 ? '+' : '-'}${Math.floor(size / 60)}${rest ? `:${String(rest).padStart(2, '0')}` : ''}`;
  return { text, one: size === 60 };
}

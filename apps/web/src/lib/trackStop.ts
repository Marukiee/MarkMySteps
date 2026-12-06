/**
 * Trips whose tracking the user stopped on purpose.
 *
 * A trip with auto-track on starts the tracker at every launch, so without
 * this the Stop button only lasted until the app was opened again. Kept as a
 * list, like the dismissed prompt, because stopping one trip must not make the
 * app forget another.
 */

const STOPPED_KEY = 'mms.trackprompt.stopped';

function read(): string[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(STOPPED_KEY) ?? '[]');
    return Array.isArray(parsed) ? parsed.filter((x): x is string => typeof x === 'string') : [];
  } catch {
    return [];
  }
}

/** The user pressed Stop on this trip: auto-start must leave it alone. */
export function markStoppedByUser(tripId: string): void {
  try {
    const list = read().filter((id) => id !== tripId);
    // Old trips never come back, so the list is kept short.
    localStorage.setItem(STOPPED_KEY, JSON.stringify([...list, tripId].slice(-20)));
  } catch {
    /* storage full: the worst case is one more auto-start */
  }
}

/** The user started it again by hand: auto-start may follow again. */
export function clearStoppedByUser(tripId: string): void {
  try {
    localStorage.setItem(STOPPED_KEY, JSON.stringify(read().filter((id) => id !== tripId)));
  } catch {
    /* see above */
  }
}

export function wasStoppedByUser(tripId: string): boolean {
  return read().includes(tripId);
}

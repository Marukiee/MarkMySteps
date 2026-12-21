import { useState } from 'react';

function read(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

/** Only ever later: a list that came in short does not make old photos new again. */
export function rememberNewest(key: string, takenAt: string): void {
  try {
    if (takenAt > (localStorage.getItem(key) ?? '')) localStorage.setItem(key, takenAt);
  } catch {
    /* a browser with storage switched off keeps nothing: every visit is a first one */
  }
}

/**
 * When the newest photo of the visit before this one was taken, null on a first visit. Read once per key while the page
 * is first drawn, so before this visit is written down, and the same for as long as the page is open.
 */
export function useSeenBefore(key: string): string | null {
  const [kept, setKept] = useState(() => ({ key, seen: read(key) }));
  if (kept.key === key) return kept.seen;
  const next = { key, seen: read(key) };
  setKept(next);
  return next.seen;
}

/** Whether any of these photos was taken after the newest one you had seen. */
export function newSince(photos: { takenAt: string }[], seen: string): boolean {
  return photos.some((m) => m.takenAt > seen);
}

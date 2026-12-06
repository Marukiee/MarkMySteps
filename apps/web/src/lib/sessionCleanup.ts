import { clearPoints } from '../tracking/buffer';
import { stopTracking } from '../tracking/tracker';
import { clearDataCache, clearThumbCache } from './offlineCache';
import { clearPendingWrites } from './pendingWrites';

let running: Promise<void> | null = null;

/** Whose queued edits and route points were kept when a session expired. */
const UNSENT_OWNER_KEY = 'mms.unsent.owner';

/**
 * Removes what the session that just ended left on the device: the offline read
 * cache (trips, notes, photo thumbnails), the queued edits, the running
 * location tracker and the GPS points not yet uploaded.
 *
 * Without it the next person to sign in on the same device could read the
 * previous one's trips offline, replay their queued edits under their own
 * identity, and have the old account's phone keep recording its position.
 *
 * `keepUnsentFor`: a session the server ended (not one the person ended) keeps
 * the queued edits and the route points for that user id, so nothing recorded
 * offline is lost when they sign in again. settleUnsent() decides at the next
 * sign-in.
 *
 * Every step is best-effort: one that fails must not stop the others, and
 * signing out must finish whatever happens here.
 */
export function wipeSessionData(options: { keepUnsentFor?: string | null } = {}): Promise<void> {
  const keepFor = options.keepUnsentFor ?? null;
  // Stopping the tracker flushes once more, which can end in a 401 and so in
  // another logout: that must not start a second wipe on top of this one.
  if (running) return running;
  const run = async () => {
    try {
      if (keepFor) localStorage.setItem(UNSENT_OWNER_KEY, keepFor);
      else localStorage.removeItem(UNSENT_OWNER_KEY);
    } catch {
      /* best-effort */
    }
    if (!keepFor) {
      try {
        clearPendingWrites();
      } catch {
        /* best-effort */
      }
    }
    await Promise.allSettled([clearDataCache(), clearThumbCache()]);
    // After the tracker has stopped, so the fixes it still hands over are
    // buffered before the buffer is emptied, not after.
    await stopTracking().catch(() => undefined);
    if (!keepFor) await clearPoints().catch(() => undefined);
  };
  running = run().finally(() => {
    running = null;
  });
  return running;
}

/**
 * At sign-in: edits and route points kept from an expired session go to the
 * same person (they are replayed and uploaded as usual) and are dropped for
 * anyone else, who must never send them under their own name.
 */
export async function settleUnsent(userId: string): Promise<void> {
  let owner: string | null = null;
  try {
    owner = localStorage.getItem(UNSENT_OWNER_KEY);
    localStorage.removeItem(UNSENT_OWNER_KEY);
  } catch {
    return;
  }
  if (!owner || owner === userId) return;
  try {
    clearPendingWrites();
  } catch {
    /* best-effort */
  }
  await clearPoints().catch(() => undefined);
}

/**
 * A quiet start after a reload the app does itself (changing the language).
 *
 * The page is meant to come back as it was, only in other words. Its entrance
 * animations would play again, each with its own delay, so some lines rose in
 * while others were simply there (Mark). For the first moments every animation
 * with an end is run to that end before it is drawn, so the whole page is there
 * in one frame. Endless ones (a slowly turning background) carry on as always.
 */

/** Set just before the reload, read once on the way back. */
export const QUIET_START_KEY = 'mms.quietStart';

/** Long enough for the page and the data it fetches first to be on screen. */
const QUIET_MS = 1500;

export function quietStartIfAsked(): void {
  let asked = false;
  try {
    asked = sessionStorage.getItem(QUIET_START_KEY) === '1';
    sessionStorage.removeItem(QUIET_START_KEY);
  } catch {
    return;
  }
  if (!asked || typeof document.getAnimations !== 'function') return;
  const until = performance.now() + QUIET_MS;
  const settle = (now: number) => {
    // Before the frame is drawn: asking for the animations brings the styles up to date first, so an element
    // React has just put in is caught before it is ever shown at its starting point.
    for (const animation of document.getAnimations()) {
      if (animation.playState === 'finished') continue;
      if (animation.effect?.getComputedTiming().endTime === Infinity) continue;
      try {
        animation.finish();
      } catch {
        /* one that cannot finish (paused at rate 0) stays as it is */
      }
    }
    if (now < until) requestAnimationFrame(settle);
  };
  requestAnimationFrame(settle);
}

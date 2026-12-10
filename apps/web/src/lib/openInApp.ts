/**
 * "Open in de app" on a share link (Mark): the app follows the trip without an account (docs/VOLGEN.md).
 * Android gets an intent link, which opens the app when it is there and otherwise the fallback (the APK the
 * server advertises), never an error page. An iPhone gets the app's own scheme.
 */

/** The Android app's package: the store build's (the Dev build next to it ends in .next). */
export const ANDROID_PACKAGE = 'nl.markmaaktmedia.markmysteps';

export type Phone = 'android' | 'ios' | null;

/** Which phone this is, or null on a computer (where there is no app to open). */
export function phoneOf(userAgent: string, touchPoints = 0): Phone {
  if (/Android/i.test(userAgent)) return 'android';
  // iPadOS asks for the desktop site and says Macintosh; its touch screen gives it away.
  if (/iPhone|iPad|iPod/i.test(userAgent) || (/Macintosh/i.test(userAgent) && touchPoints > 1)) return 'ios';
  return null;
}

/** The share link itself, without anything a visit added to the address. */
export function shareUrlOf(origin: string, slug: string): string {
  return `${origin}/s/${encodeURIComponent(slug)}`;
}

/** The app's own link for following a trip. */
export function followLink(shareUrl: string): string {
  return `markmysteps://follow?link=${encodeURIComponent(shareUrl)}`;
}

/** The same for Chrome on Android: opens the app, or the fallback when it is not installed. */
export function androidIntent(shareUrl: string, fallback: string | null): string {
  const back = fallback ? `;S.browser_fallback_url=${encodeURIComponent(fallback)}` : '';
  return `intent://follow?link=${encodeURIComponent(shareUrl)}#Intent;scheme=markmysteps;package=${ANDROID_PACKAGE}${back};end`;
}

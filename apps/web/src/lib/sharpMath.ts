/**
 * Which piece of a photo to read when you zoom in, the same sums as the apps' SharpMath. A part of a photo is in
 * fractions, 0 to 1, from its top left.
 */
export interface Part {
  x: number;
  y: number;
  w: number;
  h: number;
}

/** How deep a photo may be zoomed at least, also when it has no more to show. */
export const ZOOM = 6;
export const DEEPEST = 24;
/** How much around the view is read along with it, so a small move needs nothing new. */
const MARGIN = 0.15;
/** At most this many pixels in one piece; an iPhone draws no larger canvas. */
const MOST = 16_000_000;

interface Box {
  left: number;
  top: number;
  width: number;
  height: number;
}

/** The part of the photo (where it stands now, zoomed) that is inside the window. Null when none of it is. */
export function inView(photo: Box, window: { width: number; height: number }): Part | null {
  if (photo.width <= 0 || photo.height <= 0) return null;
  const at = (v: number) => Math.min(1, Math.max(0, v));
  const x = at(-photo.left / photo.width);
  const y = at(-photo.top / photo.height);
  const w = at((window.width - photo.left) / photo.width) - x;
  const h = at((window.height - photo.top) / photo.height) - y;
  return w > 0 && h > 0 ? { x, y, w, h } : null;
}

export function withMargin(p: Part): Part {
  const x = Math.max(0, p.x - p.w * MARGIN);
  const y = Math.max(0, p.y - p.h * MARGIN);
  return { x, y, w: Math.min(1, p.x + p.w * (1 + MARGIN)) - x, h: Math.min(1, p.y + p.h * (1 + MARGIN)) - y };
}

export function covers(outer: Part, inner: Part): boolean {
  const e = 1e-4;
  return (
    outer.x <= inner.x + e &&
    outer.y <= inner.y + e &&
    outer.x + outer.w >= inner.x + inner.w - e &&
    outer.y + outer.h >= inner.y + inner.h - e
  );
}

/** Every how many pixels of the file to read (1, 2, 4 or 8), with at least one for each pixel on screen. */
export function sample(filePixelsPerScreenPixel: number, piecePixels = 0, least = 1): number {
  let s = least;
  while (s < 8 && (filePixelsPerScreenPixel / (s * 2) >= 1 || piecePixels / (s * s) > MOST)) s *= 2;
  return s;
}

/**
 * The finest a file of this many pixels may be read. A browser unpacks the whole photo for any piece of it: 100
 * megapixels takes 400 MB, read at half size a quarter of that. A phone's browser gets no more than 50 at once.
 */
export function finest(filePixels: number, phone: boolean): number {
  const room = phone ? 52_000_000 : 210_000_000;
  let s = 1;
  while (s < 8 && filePixels / (s * s) > room) s *= 2;
  return s;
}

/** As far as the photo has something to show: each of its pixels two wide on screen, and never less than six times. */
export function deepest(fileWidth: number, photoWidth: number): number {
  return photoWidth <= 0 ? ZOOM : Math.min(DEEPEST, Math.max(ZOOM, (2 * fileWidth) / photoWidth));
}

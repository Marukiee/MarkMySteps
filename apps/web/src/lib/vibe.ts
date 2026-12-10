import type { CSSProperties } from 'react';

/**
 * Standing out by colour, not by darkness (Mark, all apps): something that has
 * to read better gets a light, lively tint of a colour with a deep ink of the
 * same hue, never a darker beige under dark text. As Vibe.kt on Android.
 *
 * The page gets the hue and saturation of a colour as CSS variables; the tint
 * and the ink are worked out in CSS (.cover-toned in index.css), so light and
 * dark each get their own pair without the page knowing which one is on.
 */

/** Hue (0 to 360) and saturation (0 to 1) of a #rrggbb or hsl() colour, or null. */
export function hueOf(colour: string | null | undefined): { h: number; s: number } | null {
  if (!colour) return null;
  const hsl = /^hsla?\(\s*([\d.]+)(?:deg)?[\s,]+([\d.]+)%/i.exec(colour);
  if (hsl) return { h: Number(hsl[1]), s: Number(hsl[2]) / 100 };
  const hex = /^#?([0-9a-f]{6})$/i.exec(colour.trim());
  if (!hex) return null;
  const n = parseInt(hex[1]!, 16);
  const r = ((n >> 16) & 255) / 255;
  const g = ((n >> 8) & 255) / 255;
  const b = (n & 255) / 255;
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const l = (max + min) / 2;
  const d = max - min;
  if (d === 0) return { h: 0, s: 0 };
  const s = d / (1 - Math.abs(2 * l - 1));
  let h = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  h *= 60;
  if (h < 0) h += 360;
  return { h, s };
}

/** [cover] when it has a colour to speak of, else [fallback]: the same choice as coverVars and Vibe.toneOf. */
export function toneOf(cover: string | null | undefined, fallback: string | null | undefined): string | null {
  const c = hueOf(cover);
  return c && c.s >= 0.12 ? cover! : (fallback ?? null);
}

/**
 * The variables for an element that wears [cover]'s colour: a nearly grey cover
 * says nothing about the trip (its hue would be noise), so then [fallback].
 */
export function coverVars(cover: string | null | undefined, fallback: string | null | undefined): CSSProperties | undefined {
  const fromCover = hueOf(cover);
  const hue = fromCover && fromCover.s >= 0.12 ? fromCover : hueOf(fallback);
  if (!hue) return undefined;
  return { '--cover-h': hue.h.toFixed(1), '--cover-s': `${(hue.s * 100).toFixed(1)}%` } as CSSProperties;
}

/**
 * The tone a card leans to: the cover's hue at a fixed lightness, or [fallback]'s when the cover is nearly grey.
 * A grey or dark cover gave a dull, darker card (Mark: colour, never darker); now the card only takes a hue.
 */
export function cardTone(cover: string | null | undefined, fallback: string | null | undefined): string | null {
  const c = hueOf(cover);
  const hue = c && c.s >= 0.12 ? c : hueOf(fallback);
  if (!hue) return fallback ?? null;
  return `hsl(${hue.h.toFixed(1)} ${Math.round(Math.max(hue.s, 0.35) * 100)}% 55%)`;
}

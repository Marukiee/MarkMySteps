import { useEffect, useState } from 'react';
import { loadImage } from '../components/AuthImage';

/**
 * The tone of a trip's cover photo, for the fact tiles under it.
 *
 * As the native trip page: the figures are tinted with the colour of the
 * picture above them, so they read as part of the cover and still stand off
 * the page. Worked out once per cover and kept in this browser, so the tiles
 * open in their own colour instead of turning from grey a moment later.
 */

// v2: the lively colour instead of the average, so tones kept by the old way are worked out again.
const KEY = 'mms.coverTone2.';

function remembered(key: string): string | null {
  try {
    return localStorage.getItem(KEY + key);
  } catch {
    return null;
  }
}

function remember(key: string, tone: string): void {
  try {
    localStorage.setItem(KEY + key, tone);
  } catch {
    // Private window or full storage: the tone is simply worked out again.
  }
}

/**
 * The lively colour of the picture, as the apps take Palette's vibrant swatch:
 * the colourful, not too dark or light pixels grouped by hue, and the group
 * that weighs most (many pixels, strong colour) gives its average. A picture
 * without such pixels falls back to its average, pulled to its colourful part.
 */
function sample(url: string): Promise<string | null> {
  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.onload = () => {
      try {
        const size = 32;
        const canvas = document.createElement('canvas');
        canvas.width = size;
        canvas.height = size;
        const ctx = canvas.getContext('2d', { willReadFrequently: true });
        if (!ctx) return resolve(null);
        ctx.drawImage(img, 0, 0, size, size);
        const data = ctx.getImageData(0, 0, size, size).data;
        const BINS = 12;
        const bins = Array.from({ length: BINS }, () => ({ r: 0, g: 0, b: 0, w: 0 }));
        let ar = 0;
        let ag = 0;
        let ab = 0;
        let aw = 0;
        for (let i = 0; i < data.length; i += 4) {
          const pr = data[i]!;
          const pg = data[i + 1]!;
          const pb = data[i + 2]!;
          const max = Math.max(pr, pg, pb) / 255;
          const min = Math.min(pr, pg, pb) / 255;
          const l = (max + min) / 2;
          const d = max - min;
          const s = d === 0 ? 0 : d / (1 - Math.abs(2 * l - 1));
          const w = 1 + d * 3;
          ar += pr * w;
          ag += pg * w;
          ab += pb * w;
          aw += w;
          if (s < 0.35 || l < 0.2 || l > 0.8) continue;
          const r = pr / 255;
          const g = pg / 255;
          const b = pb / 255;
          let h = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
          h = (h * 60 + 360) % 360;
          const bin = bins[Math.floor(h / (360 / BINS)) % BINS]!;
          const vw = s * s;
          bin.r += pr * vw;
          bin.g += pg * vw;
          bin.b += pb * vw;
          bin.w += vw;
        }
        const best = bins.reduce((a, c) => (c.w > a.w ? c : a));
        const hex = (v: number, w: number) => Math.round(v / w).toString(16).padStart(2, '0');
        // A handful of colourful pixels is no colour of the picture: then its average.
        if (best.w > size * size * 0.01) return resolve(`#${hex(best.r, best.w)}${hex(best.g, best.w)}${hex(best.b, best.w)}`);
        if (aw === 0) return resolve(null);
        resolve(`#${hex(ar, aw)}${hex(ag, aw)}${hex(ab, aw)}`);
      } catch {
        // A picture from another origin without permission taints the canvas.
        resolve(null);
      }
    };
    img.onerror = () => resolve(null);
    img.src = url;
  });
}

/**
 * The cover's tone, or null while it is not known (and for a trip without a
 * cover photo, where the caller uses the trip's own colour).
 */
export function useCoverTone(coverId: string | null | undefined, src?: string): string | null {
  return useCoverToneState(coverId, src).tone;
}

/**
 * The cover's tone, and whether it is settled: known, or found to have none. A share link waits for that before it
 * shows itself, so the page opens in its colour instead of changing colour a moment later.
 */
export function useCoverToneState(
  coverId: string | null | undefined,
  src?: string,
): { tone: string | null; settled: boolean } {
  const [found, setFound] = useState<{ id: string; tone: string | null } | null>(() => {
    const known = coverId ? remembered(coverId) : null;
    return coverId && known ? { id: coverId, tone: known } : null;
  });
  useEffect(() => {
    if (!coverId) return;
    const known = remembered(coverId);
    if (known) {
      setFound({ id: coverId, tone: known });
      return;
    }
    let cancelled = false;
    // A share link names its own picture (its token rides in the address), the app asks with its login.
    (src ? Promise.resolve(src) : loadImage(`/media/${coverId}/thumbnail?size=thumbnail`))
      .then(sample)
      .then((tone) => {
        if (cancelled) return;
        if (tone) remember(coverId, tone);
        setFound({ id: coverId, tone });
      })
      .catch(() => {
        if (!cancelled) setFound({ id: coverId, tone: null });
      });
    return () => {
      cancelled = true;
    };
  }, [coverId, src]);
  const mine = coverId && found?.id === coverId ? found : null;
  return { tone: mine?.tone ?? null, settled: !coverId || mine !== null };
}

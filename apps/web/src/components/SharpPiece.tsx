import { useEffect, useRef } from 'react';
import type { MediaItem } from '../api/types';
import { fetchOriginal, type SrcFor } from '../lib/photoSave';
import { covers, deepest, finest, inView, sample, withMargin, type Part } from '../lib/sharpMath';

/** Safari (every browser on an iPhone): reads HEIC, and unpacks a photo smaller when it is drawn at half size. */
const APPLE = typeof navigator !== 'undefined' && /apple/i.test(navigator.vendor);

/** A phone or tablet: little memory for a page, so a large photo is read at half size there (see finest). */
const onPhone = () => window.matchMedia('(pointer: coarse)').matches;

/** The photo's own file, opened; null when this browser cannot show it (HEIC outside Safari). Throws when it cannot be had. */
async function open(item: MediaItem, srcFor: SrcFor | undefined, signal: AbortSignal): Promise<HTMLImageElement | null> {
  const res = await fetchOriginal(item, srcFor, signal);
  if (!res.ok) throw new Error(`original: ${res.status}`);
  const type = res.headers.get('content-type') ?? '';
  if (!type.startsWith('image/') || (/hei[cf]/.test(type) && !APPLE)) {
    void res.body?.cancel();
    return null;
  }
  const image = new Image();
  const url = URL.createObjectURL(await res.blob());
  try {
    await new Promise((ok, no) => {
      image.onload = ok;
      image.onerror = no;
      image.src = url;
    });
    // Unpacked off the main thread, at full size: not in Safari, which does it again for every piece, nor on a phone.
    if (!APPLE && !onPhone()) await image.decode();
    return image;
  } catch {
    URL.revokeObjectURL(url);
    return null;
  }
}

/**
 * Zoomed in further than the photo on screen (a copy of about 1440 pixels) is sharp, the piece in view is read from the
 * photo's own file and lies exactly over it. The file is only fetched once you zoom in, never for just looking.
 */
export function SharpPiece({
  item,
  view,
  settling,
  srcFor,
  onDeepest,
}: {
  item: MediaItem;
  /** How the photo is framed now; a new object for every move. */
  view: { scale: number };
  /** The photo is still gliding to that frame. */
  settling: boolean;
  srcFor?: SrcFor;
  /** How deep this photo may be zoomed, once its file is known. */
  onDeepest: (zoom: number) => void;
}) {
  const frame = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const drawn = useRef<{ part: Part; sample: number } | null>(null);
  const file = useRef<{ ask: Promise<HTMLImageElement | null> | null; image: HTMLImageElement | null; wait: number; gone: AbortController }>(null);
  const latest = useRef({ view, onDeepest });
  latest.current = { view, onDeepest };

  useEffect(() => {
    const mine = { ask: null, image: null as HTMLImageElement | null, wait: 0, gone: new AbortController() };
    file.current = mine;
    return () => {
      mine.gone.abort();
      if (mine.image) {
        URL.revokeObjectURL(mine.image.src);
        mine.image.removeAttribute('src');
      }
    };
  }, [item.id]);

  const sharpen = async () => {
    const f = file.current;
    const photo = frame.current?.parentElement?.querySelector<HTMLImageElement>('img.lightbox-img');
    if (!f || !photo || latest.current.view.scale <= 1.02) return;
    const dpr = window.devicePixelRatio || 1;
    const wide = photo.offsetWidth * dpr;
    if (wide * latest.current.view.scale < photo.naturalWidth * 0.9) return;
    if (!f.image) {
      const saving = (navigator as { connection?: { saveData?: boolean } }).connection?.saveData;
      if (saving || f.ask || Date.now() < f.wait) return;
      f.ask = open(item, srcFor, f.gone.signal);
      // No connection is worth another try in a moment, a photo this browser cannot read is not.
      let again = Infinity;
      const image = await f.ask.catch(() => {
        again = Date.now() + 5000;
        return null;
      });
      f.ask = null;
      if (f.gone.signal.aborted) {
        if (image) URL.revokeObjectURL(image.src);
        return;
      }
      if (!image) {
        f.wait = again;
        return;
      }
      f.image = image;
    }
    const { naturalWidth: w, naturalHeight: h } = f.image;
    const box = frame.current?.getBoundingClientRect();
    const to = canvas.current;
    if (!box || !to || Math.max(w, h) <= Math.max(photo.naturalWidth, photo.naturalHeight)) return;
    const least = finest(w * h, onPhone());
    latest.current.onDeepest(deepest(w / least, wide));
    const seen = inView(box, { width: window.innerWidth, height: window.innerHeight });
    if (!seen || latest.current.view.scale <= 1.02) return;
    const part = withMargin(seen);
    const s = sample(w / (wide * latest.current.view.scale), part.w * w * part.h * h, least);
    if (drawn.current && drawn.current.sample <= s && covers(drawn.current.part, seen)) return;
    // On whole pixels of the file, so it lies exactly where it belongs.
    const x = Math.floor((part.x * w) / s) * s;
    const y = Math.floor((part.y * h) / s) * s;
    const cw = Math.max(1, Math.round((Math.min(w, Math.ceil((part.x + part.w) * w)) - x) / s));
    const ch = Math.max(1, Math.round((Math.min(h, Math.ceil((part.y + part.h) * h)) - y) / s));
    to.width = cw;
    to.height = ch;
    const ctx = to.getContext('2d');
    if (!ctx) return;
    ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(f.image, x, y, cw * s, ch * s, 0, 0, cw, ch);
    const real = { x: x / w, y: y / h, w: (cw * s) / w, h: (ch * s) / h };
    to.style.left = `${real.x * 100}%`;
    to.style.top = `${real.y * 100}%`;
    // As large as its own pixels and then made small again: laid out at the photo's size, Safari would first draw it
    // with no more pixels than the photo has at 1x.
    const k = latest.current.view.scale;
    to.style.width = `${cw / dpr}px`;
    to.style.height = `${ch / dpr}px`;
    to.style.transform = `scale(${(real.w * box.width * dpr) / k / cw}, ${(real.h * box.height * dpr) / k / ch})`;
    to.hidden = false;
    drawn.current = { part: real, sample: s };
  };

  // A turned phone or a smaller window lays the photo out anew: the piece is measured again.
  useEffect(() => {
    const el = frame.current;
    if (!el) return;
    const watch = new ResizeObserver(() => {
      if (!drawn.current) return;
      drawn.current = null;
      if (canvas.current) canvas.current.hidden = true;
      void sharpen();
    });
    watch.observe(el);
    return () => watch.disconnect();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Once the photo lies still: reading a piece takes a moment, and a moving finger must not wait for it.
  useEffect(() => {
    if (view.scale <= 1.02) {
      drawn.current = null;
      const c = canvas.current;
      if (c) {
        c.hidden = true;
        c.width = c.height = 0;
      }
      return;
    }
    const timer = window.setTimeout(() => void sharpen(), settling ? 300 : 120);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [view, settling, item.id]);

  return (
    <div ref={frame} className="lightbox-sharp" aria-hidden="true">
      <canvas ref={canvas} hidden />
    </div>
  );
}

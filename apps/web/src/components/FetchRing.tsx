import { useEffect, useState } from 'react';
import { t } from '../i18n';

const ROUND = 2 * Math.PI * 7.75;

/**
 * A small ring (beside the close button, on a phone under the day) while the sharp photo is still coming in for what you zoomed in on. It fills with
 * what is in (null: not known, then it turns), and waits a moment before it shows: a file that is nearly there needs none.
 */
export function FetchRing({ part }: { part: number | null | undefined }) {
  const busy = part !== undefined;
  const [state, setState] = useState<'off' | 'on' | 'leaving'>('off');
  const [last, setLast] = useState<number | null>(0);
  if (part !== undefined && part !== last) setLast(part);
  useEffect(() => {
    if (busy) {
      const timer = window.setTimeout(() => setState('on'), 350);
      return () => window.clearTimeout(timer);
    }
    setState((s) => (s === 'on' ? 'leaving' : 'off'));
    // As long as lightbox.css takes for it.
    const timer = window.setTimeout(() => setState('off'), 400);
    return () => window.clearTimeout(timer);
  }, [busy]);
  if (state === 'off') return null;
  // Gone means in: the ring closes before it fades.
  const shown = busy ? last : 1;
  return (
    <div
      className={`lightbox-fetch ${state === 'leaving' ? 'leaving' : ''}`}
      role="status"
      aria-label={t('trip.viewer.sharpening')}
    >
      <svg viewBox="0 0 18 18" width="18" height="18" className={shown === null ? 'turning' : ''} aria-hidden="true">
        <circle cx="9" cy="9" r="7.75" />
        <circle cx="9" cy="9" r="7.75" strokeDasharray={ROUND} strokeDashoffset={ROUND * (1 - (shown ?? 0.25))} />
      </svg>
    </div>
  );
}

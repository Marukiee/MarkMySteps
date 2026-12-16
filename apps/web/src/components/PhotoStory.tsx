import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { CSSProperties, FormEvent } from 'react';
import type { MediaItem } from '../api/types';
import { t } from '../i18n';
import { characters, fitName } from '../lib/nameLimits';
import { Icon } from './Icon';
import './photostory.css';

/** How long a story may get, as on the server. */
export const STORY_LIMIT = 1000;

/** What the viewer needs to let someone write a story: the app's own, never the share page's. */
export interface StoryAdapter {
  /** Saves the story (an empty text takes it away) and resolves once it is stored. */
  save: (item: MediaItem, text: string) => Promise<void>;
}

/** The size of the text, in CSS pixels: about 16 with a line of 23. */
const LINE = 23;
const CLOSED_LINES = 3;
/** Opened, it grows to about this much of the screen and then scrolls inside. */
const OPEN_SHARE = 0.4;

type Fold = 'closed' | 'open' | 'closing';

/** How a closed story is cut: how many lines, and whether it ends on the dots or simply stops at a paragraph. */
interface Cut {
  lines: number;
  dots: boolean;
}

/**
 * Where the closed story is cut. Never on an empty line: when the third line is blank only two show (or one). And
 * when the cut falls right at the end of a paragraph, the dots would hang on its last word ("ook zo.…") or stand
 * alone, so there it simply stops, at a whole line, and the tap still opens it.
 */
function cutOf(node: HTMLElement): Cut {
  const text = node.firstChild;
  if (!text || text.nodeType !== Node.TEXT_NODE) return { lines: CLOSED_LINES, dots: true };
  const top = node.getBoundingClientRect().top;
  const filled = new Set<number>();
  const range = document.createRange();
  const length = (text as Text).length;
  for (let i = 0; i < length; i++) {
    if (/\s/.test((text as Text).data[i]!)) continue;
    range.setStart(text, i);
    range.setEnd(text, i + 1);
    const r = range.getBoundingClientRect();
    if (r.height > 0) filled.add(Math.round((r.top - top) / LINE));
  }
  let lines = CLOSED_LINES;
  while (lines > 1 && !filled.has(lines - 1)) lines -= 1;
  return { lines, dots: filled.has(lines) };
}

/**
 * The story at the bottom of the viewer: white on the veil, three lines at most, the rest behind a tap.
 *
 * A tap opens it (the height glides) to about 40% of the screen and then the text scrolls; another tap folds it
 * back. It is only a button when there is more to read. Another photo is another element (the viewer keys it),
 * so one story never fades through the next.
 */
export function StoryText({ text }: { text: string }) {
  const el = useRef<HTMLElement | null>(null);
  const [fold, setFold] = useState<Fold>('closed');
  const [more, setMore] = useState(false);
  const [cut, setCut] = useState<Cut>({ lines: CLOSED_LINES, dots: true });
  const [height, setHeight] = useState<number | null>(null);
  const [scrolls, setScrolls] = useState(false);

  // Is there more than three lines? Measured while it is clamped, again when the width changes.
  useLayoutEffect(() => {
    const node = el.current;
    if (!node || fold !== 'closed') return;
    const measure = () => {
      setMore(node.scrollHeight > node.clientHeight + 1);
      const next = cutOf(node);
      setCut((c) => (c.lines === next.lines && c.dots === next.dots ? c : next));
    };
    measure();
    const ro = new ResizeObserver(measure);
    ro.observe(node);
    return () => ro.disconnect();
  }, [text, fold, more]);

  // Opening: from the three lines to the room it needs (never more than the share of the screen).
  useLayoutEffect(() => {
    if (fold !== 'open') return;
    const node = el.current;
    if (!node) return;
    const full = node.scrollHeight;
    const cap = Math.round(window.innerHeight * OPEN_SHARE);
    const frame = requestAnimationFrame(() => setHeight(Math.min(full, cap)));
    const done = window.setTimeout(() => setScrolls(full > cap), 300);
    return () => {
      cancelAnimationFrame(frame);
      window.clearTimeout(done);
    };
  }, [fold]);

  // Closing: the height glides back, and only then do the dots come back.
  useEffect(() => {
    if (fold !== 'closing') return;
    const timer = window.setTimeout(() => {
      setFold('closed');
      setHeight(null);
    }, 280);
    return () => window.clearTimeout(timer);
  }, [fold]);

  const toggle = () => {
    if (fold === 'open') {
      if (el.current) el.current.scrollTop = 0;
      setScrolls(false);
      setHeight(LINE * cut.lines);
      setFold('closing');
    } else if (fold === 'closed') {
      setHeight(LINE * cut.lines);
      setFold('open');
    }
  };

  const className = `lightbox-story-text ${fold === 'closed' ? (cut.dots ? 'clamped' : 'cut') : ''} ${scrolls ? 'scrolls' : ''}`;
  // Closed, the lines it shows are the cut's (two when the third would be blank).
  const style = {
    ...(height === null ? null : { height }),
    '--lines': cut.lines,
  } as CSSProperties;

  return (
    <div className="lightbox-story">
      {more ? (
        <button
          type="button"
          ref={(n) => {
            el.current = n;
          }}
          className={className}
          style={style}
          aria-expanded={fold === 'open'}
          title={fold === 'open' ? t('trip.story.less') : t('trip.story.more')}
          onClick={(e) => {
            e.stopPropagation();
            toggle();
          }}
        >
          {text}
        </button>
      ) : (
        <p
          ref={(n) => {
            el.current = n;
          }}
          className={className}
          style={style}
          onClick={(e) => e.stopPropagation()}
        >
          {text}
        </p>
      )}
    </div>
  );
}

/**
 * The small panel to write a story: the dark sheet the comments use, a title and a round cross, a field that grows
 * and one wide button. Saving closes it with the text already in place; if saving fails it stays open with the
 * text still in the field.
 */
export function StoryPanel({
  item,
  adapter,
  closing,
  onClose,
}: {
  item: MediaItem;
  adapter: StoryAdapter;
  closing: boolean;
  onClose: () => void;
}) {
  const before = item.caption ?? '';
  const [text, setText] = useState(before);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);
  const [over, setOver] = useState(false);
  const field = useRef<HTMLTextAreaElement>(null);

  // The cursor is in the field at once, at the end of what was there.
  useEffect(() => {
    const node = field.current;
    if (!node) return;
    node.focus({ preventScroll: true });
    node.setSelectionRange(node.value.length, node.value.length);
  }, []);

  const full = characters(text).length >= STORY_LIMIT;
  const tell = over && full;
  const note = t('common.nameTooLong', { max: STORY_LIMIT });
  const unchanged = text.trim() === before.trim();
  const removing = before.trim() !== '' && text.trim() === '';

  async function submit(e?: FormEvent) {
    e?.preventDefault();
    if (unchanged || busy) return;
    setBusy(true);
    setError(false);
    try {
      await adapter.save(item, text.trim());
      onClose();
    } catch {
      setError(true);
    } finally {
      setBusy(false);
    }
  }

  const title = item.assetType === 'VIDEO' ? t('trip.story.titleVideo') : t('trip.story.titlePhoto');

  return (
    <section
      className={`photo-comments story-panel ${closing ? 'closing' : ''}`}
      role="dialog"
      aria-label={title}
      onClick={(e) => e.stopPropagation()}
      onTouchStart={(e) => e.stopPropagation()}
    >
      <header className="story-head">
        <strong>{title}</strong>
        <button type="button" className="story-close" aria-label={t('common.close')} onClick={onClose}>
          <Icon name="close" size={18} />
        </button>
      </header>
      <form className="photo-comments-form story-form" onSubmit={submit}>
        <textarea
          ref={field}
          rows={3}
          value={text}
          placeholder={t('trip.story.placeholder')}
          aria-label={title}
          aria-describedby={tell ? 'story-note' : undefined}
          onChange={(e) => {
            const node = e.target;
            const fitted = fitName(text, node.value, STORY_LIMIT);
            if (fitted.caret !== null) {
              node.value = fitted.text;
              node.setSelectionRange(fitted.caret, fitted.caret);
            }
            setOver(fitted.caret !== null || (tell && characters(fitted.text).length >= STORY_LIMIT));
            if (fitted.text !== text) setText(fitted.text);
          }}
          onBlur={() => setOver(false)}
        />
        {/* The same line as under a name that is full, no counter: only once something did not fit. */}
        <div className="name-note" data-open={tell} aria-hidden="true">
          <span id="story-note">{note}</span>
        </div>
        <span className="name-said" role="status">
          {tell ? note : ''}
        </span>
        {error && (
          <p className="photo-comments-error" role="alert">
            {t('settings.saveFailed')}
          </p>
        )}
        <button
          type="submit"
          className={`btn ${removing ? 'btn-danger' : 'btn-primary'} story-save`}
          disabled={unchanged || busy}
        >
          {busy ? t('common.saving') : removing ? t('trip.story.remove') : t('common.save')}
        </button>
      </form>
    </section>
  );
}

/** On a photo in the timeline or on the share page: three lines of text, the last one shorter. Not a button. */
export function StoryFlag({ caption }: { caption?: string | null }) {
  if (!caption?.trim()) return null;
  return (
    <span className="story-flag" role="img" aria-label={t('trip.story.flag')}>
      <Icon name="lines" size={13} />
    </span>
  );
}

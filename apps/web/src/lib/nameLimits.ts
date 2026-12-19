/**
 * How long a name may get while it is typed: the same numbers in the web, Android and iPhone app (docs/DESIGN.md).
 * The server allows more on purpose. Names from before, imports and backups stay as they are, so nothing but a
 * field someone types in may use these.
 */
export const NAME_LIMITS = {
  trip: 40,
  username: 20,
  person: 30,
  guest: 30,
  stop: 50,
  summary: 40,
  subtitle: 60,
} as const;

/**
 * How much of a trip's name its small card on the globe shows: "ZomerZwedenVakantie 2026" and a few more (Mark: the
 * cards were far too wide). A longer name ends in dots there.
 */
export const GLOBE_NAME = 27;

const segmenter =
  typeof Intl !== 'undefined' && 'Segmenter' in Intl
    ? new Intl.Segmenter(undefined, { granularity: 'grapheme' })
    : null;

/** The characters as you see them: an emoji of a family or a flag is one, as on the iPhone. */
export function characters(text: string): string[] {
  return segmenter ? Array.from(segmenter.segment(text), (s) => s.segment) : Array.from(text);
}

/**
 * What a field keeps of an edit. Taking something away is always fine, also in a name from before that is too
 * long. What is put in only goes as far as there is room: typing stops, and a paste is cut, never the text that
 * was already there. `caret` is where the cursor belongs (in the units of a
 * string) when something did not fit, else null.
 */
export function fitName(before: string, after: string, limit: number): { text: string; caret: number | null } {
  const was = characters(before);
  const now = characters(after);
  if (now.length <= limit) return { text: after, caret: null };
  let head = 0;
  while (head < was.length && head < now.length && was[head] === now[head]) head += 1;
  let tail = 0;
  while (tail < was.length - head && tail < now.length - head && was[was.length - 1 - tail] === now[now.length - 1 - tail])
    tail += 1;
  const put = now.slice(head, now.length - tail);
  if (put.length === 0) return { text: after, caret: null };
  const room = limit - head - tail;
  const start = now.slice(0, head).join('');
  if (room <= 0) {
    // Nothing fits. What was selected under it stays too: an edit that cannot be done changes nothing.
    return { text: before, caret: start.length };
  }
  const kept = put.slice(0, room).join('');
  return { text: start + kept + now.slice(now.length - tail).join(''), caret: start.length + kept.length };
}

/** A name inside a sentence (a dialog, a notice). One from before the limits is cut there, so the rest can be read. */
export function inSentence(name: string, most: number = NAME_LIMITS.trip): string {
  const c = characters(name);
  return c.length <= most ? name : `${c.slice(0, most - 1).join('').trimEnd()}…`;
}

/**
 * The name a new summary gets: the trip and what it covers, "Georgie 2026 · Hele reis". Longer than a summary's name may
 * be, it is only what it covers: the summary sits in its trip anyway.
 */
export function summaryName(trip: string, scope: string): string {
  const both = `${trip} · ${scope}`;
  return characters(both).length <= NAME_LIMITS.summary ? both : scope;
}

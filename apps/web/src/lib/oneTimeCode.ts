/** How many digits a code from an authenticator app has. */
export const CODE_LENGTH = 6;

/** Only the digits of what was typed or pasted, at most six: "123 456" and "12-34-56" both give 123456. */
export function codeDigits(raw: string): string {
  return raw.replace(/\D/g, "").slice(0, CODE_LENGTH);
}

/**
 * The code after an edit. A whole code that arrives at once (pasted, filled in
 * by a password manager, the keyboard's suggestion) replaces what was there,
 * wherever it landed; otherwise the digits as they stand. So pasting into the
 * fourth box after three typed digits gives the pasted code, not three old
 * digits and the first three pasted. The same rule as the Android app.
 */
export function nextCode(old: string, next: string): string {
  let start = 0;
  while (
    start < old.length &&
    start < next.length &&
    old[start] === next[start]
  )
    start++;
  let end = 0;
  while (
    end < old.length - start &&
    end < next.length - start &&
    old[old.length - 1 - end] === next[next.length - 1 - end]
  )
    end++;
  const added = codeDigits(next.slice(start, next.length - end));
  return added.length === CODE_LENGTH ? added : codeDigits(next);
}

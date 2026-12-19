import { describe, expect, it } from 'vitest';
import { characters, fitName, GLOBE_NAME, inSentence, summaryName } from './nameLimits';

const family = '👨‍👩‍👧';
const a = (n: number) => 'a'.repeat(n);
const fit = (before: string, after: string, limit = 40) => fitName(before, after, limit).text;

describe('characters', () => {
  it('counts what you see, as the iPhone does', () => {
    expect(characters(family)).toHaveLength(1);
    expect(characters('🇳🇱🇬🇪')).toHaveLength(2);
    expect(characters('é')).toHaveLength(1);
  });
});

describe('fitName', () => {
  it('lets a name grow up to its limit and then stops', () => {
    expect(fit(a(39), a(40))).toBe(a(40));
    expect(fit(a(40), a(41))).toBe(a(40));
  });

  it('cuts a paste, never the text that was there', () => {
    expect(fit('', a(60))).toBe(a(40));
    const before = 'Begin ' + a(30) + ' eind';
    const { text, caret } = fitName(before, 'Begin xyzxyz' + a(30) + ' eind', 44);
    expect(text).toBe('Begin xyz' + a(30) + ' eind');
    expect(caret).toBe(9);
  });

  it('typing in the middle of a full name leaves it and the cursor alone', () => {
    const full = 'b' + a(39);
    expect(fitName(full, 'bX' + a(39), 40)).toEqual({ text: full, caret: 1 });
  });

  it('never splits an emoji', () => {
    expect(fit(a(39), a(39) + family + family)).toBe(a(39) + family);
    expect(fit(a(39), a(39) + '🇳🇱🇬🇪')).toBe(a(39) + '🇳🇱');
    expect(fit(a(40), a(40) + family)).toBe(a(40));
    // An accent typed on the last letter is still that letter.
    expect(fit(a(39) + 'e', a(39) + 'é')).toBe(a(39) + 'é');
  });

  it('a longer name from before stays, and only gets shorter', () => {
    const old = 'Rondreis ' + a(111);
    expect(fit(old, old)).toBe(old);
    expect(fit(old, old.slice(0, -1))).toBe(old.slice(0, -1));
    expect(fit(old, old + 'x')).toBe(old);
    expect(fit(old, 'Rond' + old.slice(9))).toBe('Rond' + old.slice(9));
    // All of it selected and something new pasted over it: a new name, so cut at the limit.
    expect(fit(old, 'z'.repeat(60))).toBe('z'.repeat(40));
  });
});

describe('caret', () => {
  it('is only there when something did not fit, which is when the field says so', () => {
    expect(fitName(a(39), a(40), 40).caret).toBeNull();
    expect(fitName(a(40), a(41), 40).caret).not.toBeNull();
    expect(fitName('', a(60), 40).caret).not.toBeNull();
    expect(fitName(a(120), a(119), 40).caret).toBeNull();
  });
});

describe('inSentence', () => {
  it('cuts only a name from before the limits', () => {
    expect(inSentence(a(40))).toBe(a(40));
    expect(inSentence(a(120))).toBe(`${a(39)}…`);
  });
  it('shows Marks longest name whole on the globe, with three characters to spare', () => {
    for (const name of ['ZomerZwedenVakantie 2026', 'ZomerZwedenVakantie 2026 en']) expect(inSentence(name, GLOBE_NAME)).toBe(name);
    expect(inSentence('ZomerZwedenVakantie 2026 met', GLOBE_NAME)).toBe('ZomerZwedenVakantie 2026 m…');
  });
});

describe('summaryName', () => {
  it('keeps the trip in front when it fits', () => {
    expect(summaryName('Georgie 2026', 'Hele reis')).toBe('Georgie 2026 · Hele reis');
  });
  it('is only the scope when both are too long together', () => {
    expect(summaryName('Een hele lange reisnaam van veertig tek', 'Hele reis')).toBe('Hele reis');
  });
});

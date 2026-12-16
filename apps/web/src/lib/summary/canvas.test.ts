import { describe, expect, it, vi } from 'vitest';

// Drawn shapes are made as the file loads; a browser thing, not needed here.
vi.hoisted(() => {
  (globalThis as { Path2D?: unknown }).Path2D = class {};
});
vi.mock('../../api/client', () => ({ fetchBlobUrl: () => Promise.reject(new Error('no server here')) }));
vi.mock('../../i18n', () => ({ t: (key: string) => key, intlLocale: () => 'nl-NL' }));

import { cutTo, layoutText } from './canvas';

// A pretend canvas on which every character is half as wide as the type is high.
const ctx = {
  font: '',
  measureText(this: { font: string }, text: string) {
    return { width: (Array.from(text).length * Number(/(\d+(?:\.\d+)?)px/.exec(this.font)?.[1] ?? 20)) / 2 };
  },
} as unknown as CanvasRenderingContext2D;
const opts = { size: 100, minSize: 60, lines: 2 };

describe('cutTo', () => {
  it('leaves what fits and ends the rest in dots, within the width', () => {
    ctx.font = '700 20px x';
    expect(cutTo(ctx, 'Wenen', 100)).toBe('Wenen');
    expect(cutTo(ctx, 'Donaudampfschifffahrt', 100)).toBe('Donaudamp…');
  });
});

describe('layoutText', () => {
  it('breaks one long word over the lines instead of running off the poster', () => {
    const { lines } = layoutText(ctx, 'Donaudampfschifffahrtsgesellschaftsreise', 900, opts);
    expect(lines).toEqual(['Donaudampfschifffahrtsgesellsc', 'haftsreise']);
  });

  it('never takes more lines than it may, nor more width', () => {
    const { lines, size } = layoutText(ctx, 'x'.repeat(120), 900, opts);
    expect(lines).toHaveLength(2);
    expect(lines[1]!.endsWith('…')).toBe(true);
    for (const line of lines) expect((line.length * size) / 2).toBeLessThanOrEqual(900);
  });

  it('shrinks first', () => {
    const { lines, size } = layoutText(ctx, 'Met de trein door Noord-Italië en Istrië', 900, opts);
    expect(lines).toHaveLength(2);
    expect(size).toBeGreaterThan(60);
    expect(lines.join(' ')).toBe('Met de trein door Noord-Italië en Istrië');
  });
});

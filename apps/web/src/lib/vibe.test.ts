import { describe, expect, it } from 'vitest';
import { cardTone } from './vibe';

describe('card tone', () => {
  it('takes the hue of a lively cover at a fixed lightness', () => {
    expect(cardTone('#d4a017', '#2f7fd4')).toMatch(/^hsl\(4\d\.\d \d+% 55%\)$/);
  });
  it('falls back to the trip colour for a nearly grey cover', () => {
    const t = cardTone('#5e635b', '#2f7fd4')!;
    expect(Number(t.slice(4).split(' ')[0])).toBeGreaterThan(200);
  });
});

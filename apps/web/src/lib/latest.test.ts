import { describe, expect, it } from 'vitest';
import { latestOnly } from './latest';

describe('latestOnly', () => {
  it('lets only the newest request apply its answer, whatever the arrival order', async () => {
    const next = latestOnly();
    let shown = '';
    const resolvers: Record<string, (v: string) => void> = {};
    const ask = (day: string) => {
      const isLatest = next();
      return new Promise<string>((resolve) => (resolvers[day] = resolve)).then((v) => {
        if (isLatest()) shown = v;
      });
    };
    const p3 = ask('day3');
    const p4 = ask('day4');
    resolvers.day4!('route 4');
    resolvers.day3!('route 3');
    await Promise.all([p3, p4]);
    expect(shown).toBe('route 4');
  });
});

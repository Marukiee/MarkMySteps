import { afterEach, describe, expect, it, vi } from 'vitest';
import { shareGet } from './shareFetch';

afterEach(() => vi.unstubAllGlobals());

describe('shareGet', () => {
  it('tells the page when the visitor token is refused', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{}', { status: 401 })));
    const expired = vi.fn();
    await expect(shareGet('abc', 'tok', 'trip', expired)).rejects.toThrow('401');
    expect(expired).toHaveBeenCalledTimes(1);
  });

  it('returns the data and stays quiet on success', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{"a":1}', { status: 200 })));
    const expired = vi.fn();
    await expect(shareGet('abc', 'tok', 'trip', expired)).resolves.toEqual({ a: 1 });
    expect(expired).not.toHaveBeenCalled();
  });
});

import { describe, expect, it } from 'vitest';
import { androidIntent, followLink, phoneOf, shareUrlOf } from './openInApp';

describe('open in the app', () => {
  it('knows a phone from a computer', () => {
    expect(phoneOf('Mozilla/5.0 (Linux; Android 15; Pixel 9) Chrome/131')).toBe('android');
    expect(phoneOf('Mozilla/5.0 (iPhone; CPU iPhone OS 19_0 like Mac OS X) Safari')).toBe('ios');
    expect(phoneOf('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Safari', 5)).toBe('ios');
    expect(phoneOf('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Safari', 0)).toBeNull();
  });

  it('hands the app the plain share link', () => {
    const url = shareUrlOf('https://example.org', 'abc_12');
    expect(url).toBe('https://example.org/s/abc_12');
    expect(followLink(url)).toBe('markmysteps://follow?link=https%3A%2F%2Fexample.org%2Fs%2Fabc_12');
  });

  it('gives Chrome a fallback for when the app is not there', () => {
    const intent = androidIntent('https://example.org/s/x', 'https://example.org/app.apk');
    expect(intent).toContain('scheme=markmysteps');
    expect(intent).toContain('package=nl.markmaaktmedia.markmysteps.next');
    expect(intent).toContain('S.browser_fallback_url=https%3A%2F%2Fexample.org%2Fapp.apk');
    expect(androidIntent('https://example.org/s/x', null)).not.toContain('browser_fallback_url');
  });
});

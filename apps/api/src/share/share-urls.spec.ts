import { cleanOrigin, serverUrl, shareUrl } from './share.service';

describe('share addresses', () => {
  const saved = { share: process.env.SHARE_URL, server: process.env.SERVER_URL };
  afterEach(() => {
    process.env.SHARE_URL = saved.share;
    process.env.SERVER_URL = saved.server;
  });

  it('takes an address with or without a slash at the end', () => {
    expect(cleanOrigin('https://share.example.com/')).toBe('https://share.example.com');
    expect(cleanOrigin(' https://Share.Example.com ')).toBe('https://share.example.com');
    expect(cleanOrigin('http://198.51.100.7:8080')).toBe('http://198.51.100.7:8080');
  });

  it('refuses anything that is not a bare address', () => {
    expect(cleanOrigin(undefined)).toBeNull();
    expect(cleanOrigin('')).toBeNull();
    expect(cleanOrigin('share.example.com')).toBeNull();
    expect(cleanOrigin('https://share.example.com/s')).toBeNull();
    expect(cleanOrigin('javascript:alert(1)')).toBeNull();
  });

  it('reads both from the environment, unset when missing', () => {
    delete process.env.SHARE_URL;
    delete process.env.SERVER_URL;
    expect(shareUrl()).toBeNull();
    expect(serverUrl()).toBeNull();
    process.env.SHARE_URL = 'https://share.example.com';
    process.env.SERVER_URL = 'https://trips.example.com/';
    expect(shareUrl()).toBe('https://share.example.com');
    expect(serverUrl()).toBe('https://trips.example.com');
  });
});

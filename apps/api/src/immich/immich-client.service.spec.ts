jest.mock('./guarded-fetch', () => ({ guardedFetch: jest.fn() }));

import { guardedFetch } from './guarded-fetch';
import { ImmichClientService } from './immich-client.service';

const fetchMock = guardedFetch as jest.MockedFunction<typeof guardedFetch>;

describe('ImmichClientService', () => {
  const client = new ImmichClientService();

  beforeEach(() => {
    fetchMock.mockReset();
    fetchMock.mockImplementation(async () => new Response('{}', { status: 200 }));
  });

  it.each([
    ['https://host/immich', 'https://host/immich/api/users/me'],
    ['https://host/immich/', 'https://host/immich/api/users/me'],
    ['https://host', 'https://host/api/users/me'],
  ])('keeps the sub path of %s for API calls', async (base, expected) => {
    await client.ping(base, 'key');
    expect(fetchMock.mock.calls[0]![0].toString()).toBe(expected);
  });

  it('keeps the sub path for thumbnails and video', async () => {
    await client.fetchThumbnail('https://host/immich', 'key', 'abc', 'thumbnail');
    await client.fetchVideo('https://host/immich', 'key', 'abc');
    expect(fetchMock.mock.calls[0]![0].toString()).toBe(
      'https://host/immich/api/assets/abc/thumbnail?size=thumbnail',
    );
    expect(fetchMock.mock.calls[1]![0].toString()).toBe(
      'https://host/immich/api/assets/abc/video/playback',
    );
  });

  it('gives up on headers that take longer than the deadline', async () => {
    jest.useFakeTimers();
    try {
      fetchMock.mockImplementation(
        (_url, init) =>
          new Promise((_resolve, reject) => {
            init?.signal?.addEventListener('abort', () => reject(new Error('aborted')));
          }),
      );
      const pending = client.fetchVideo('https://host', 'key', 'abc');
      jest.advanceTimersByTime(61_000);
      await expect(pending).rejects.toThrow('Could not reach the Immich server');
    } finally {
      jest.useRealTimers();
    }
  });

  it('does not cut a body off once the headers are in', async () => {
    jest.useFakeTimers();
    try {
      let signal: AbortSignal | undefined;
      fetchMock.mockImplementation(async (_url, init) => {
        signal = init?.signal;
        return new Response('x');
      });
      await client.fetchVideo('https://host', 'key', 'abc');
      jest.advanceTimersByTime(120_000);
      expect(signal?.aborted).toBe(false);
    } finally {
      jest.useRealTimers();
    }
  });

  it('aborts the upstream request when the caller signal fires', async () => {
    const caller = new AbortController();
    let signal: AbortSignal | undefined;
    fetchMock.mockImplementation(async (_url, init) => {
      signal = init?.signal;
      return new Response('x');
    });
    await client.fetchOriginal('https://host', 'key', 'abc', caller.signal);
    caller.abort();
    expect(signal?.aborted).toBe(true);
  });
});

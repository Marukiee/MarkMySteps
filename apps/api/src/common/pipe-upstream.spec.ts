import { PassThrough } from 'node:stream';
import { abortWhenClosed, pipeUpstream } from './pipe-upstream';

function failingResponse(): Response {
  const body = new ReadableStream<Uint8Array>({
    start(controller) {
      controller.enqueue(new Uint8Array([1, 2, 3]));
    },
    pull() {
      throw new Error('upstream died');
    },
  });
  return new Response(body);
}

describe('pipeUpstream', () => {
  it('does not throw and cuts the response when the upstream fails mid-stream', async () => {
    const res = new PassThrough();
    res.resume();
    const closed = new Promise<void>((resolve) => res.on('close', () => resolve()));
    await expect(pipeUpstream(failingResponse(), res)).resolves.toBeUndefined();
    await closed;
    expect(res.destroyed).toBe(true);
  });

  it('copies a healthy body and ends the response', async () => {
    const res = new PassThrough();
    const chunks: Buffer[] = [];
    res.on('data', (c: Buffer) => chunks.push(c));
    await pipeUpstream(new Response('hello'), res);
    expect(Buffer.concat(chunks).toString()).toBe('hello');
    expect(res.writableEnded).toBe(true);
  });

  it('ends the response when there is no body', async () => {
    const res = new PassThrough();
    res.resume();
    await pipeUpstream(new Response(null, { status: 204 }), res);
    expect(res.writableEnded).toBe(true);
  });
});

describe('abortWhenClosed', () => {
  it('aborts when the client closes before the response finished', () => {
    const res = new PassThrough();
    const signal = abortWhenClosed(res);
    expect(signal.aborted).toBe(false);
    res.destroy();
    return new Promise<void>((resolve) =>
      res.on('close', () => {
        expect(signal.aborted).toBe(true);
        resolve();
      }),
    );
  });
});

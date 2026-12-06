import { Logger } from '@nestjs/common';
import { Readable, type Writable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import type { ReadableStream as NodeReadableStream } from 'node:stream/web';

const logger = new Logger('PipeUpstream');

/**
 * A signal that fires when the client goes away before the response was fully
 * written. Handed to the upstream fetch so a closed tab stops the download
 * from Immich instead of letting it run to the end for nobody.
 */
export function abortWhenClosed(res: Writable): AbortSignal {
  const controller = new AbortController();
  res.on('close', () => {
    if (!res.writableFinished) controller.abort();
  });
  return controller.signal;
}

/**
 * Sends an upstream body to the client.
 *
 * A bare `.pipe()` leaves the source stream without an error listener, so a
 * connection that drops halfway through a photo or video crashes the whole
 * process. With `pipeline` the error is caught here. The headers are already
 * out by then, so the only honest thing left is to cut the connection (a
 * truncated body the client can see), and to note it in the log.
 */
export async function pipeUpstream(upstream: Response, res: Writable): Promise<void> {
  if (!upstream.body) {
    res.end();
    return;
  }
  try {
    await pipeline(Readable.fromWeb(upstream.body as NodeReadableStream), res);
  } catch (err) {
    logger.warn(`Streaming from Immich stopped early: ${String(err)}`);
    if (!res.destroyed) res.destroy();
  }
}

/**
 * Lets only the newest of several overlapping requests act on its answer.
 *
 * Answers can arrive in any order, so "the last one to land" is not "the last
 * one asked for". Call `next()` when a request starts and check the returned
 * function when its answer comes in.
 */
export function latestOnly(): () => () => boolean {
  let current = 0;
  return () => {
    const mine = ++current;
    return () => mine === current;
  };
}

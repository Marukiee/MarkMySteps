/**
 * One read of a public share link, with the visitor's session token.
 *
 * A 401 means the token is no longer good (it lapsed, or the owner changed the
 * link's password or revoked it). `onExpired` is told, so the page can ask
 * again instead of sitting there empty.
 */
export function shareGet<T>(
  slug: string,
  token: string,
  path: string,
  onExpired: () => void,
): Promise<T> {
  return fetch(`/api/share/${slug}/${path}`, { headers: { 'x-share-token': token } }).then((res) => {
    if (res.status === 401) onExpired();
    return res.ok ? (res.json() as Promise<T>) : Promise.reject(new Error(String(res.status)));
  });
}

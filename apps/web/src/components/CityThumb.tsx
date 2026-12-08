import { useEffect, useState } from 'react';
import { cityPhotoCandidates } from '../lib/cityphoto';
import { AuthImage } from './AuthImage';
import { Flag } from './Flag';

/** Square photo of a place with a numbered badge: a photo of the trip taken
 *  there when there is one (Mark: the place has a photo, so show it), else the
 *  Wikipedia one, else the flag. `index` below zero hides the badge: a day trip
 *  has no route number. */
export function CityThumb({
  name,
  index,
  countryCode,
  className = '',
  photoId = null,
}: {
  name: string;
  index: number;
  countryCode: string | null;
  className?: string;
  /** A photo of the trip taken at this place. */
  photoId?: string | null;
}) {
  const [src, setSrc] = useState<string | null>(null);
  /** Arrived quickly enough to be shown at once, without easing in. */
  const [instant, setInstant] = useState(false);

  // Tries each candidate photo in turn and shows the first that loads; a
  // photo that fails hands over to the next rather than leaving a broken or
  // flickering square.
  useEffect(() => {
    let cancelled = false;
    const started = performance.now();
    setSrc(null);
    // A photo of the trip itself needs nothing from Wikipedia.
    if (photoId) return;
    void cityPhotoCandidates(name).then((list) => {
      const tryAt = (i: number) => {
        if (cancelled || i >= list.length) return;
        const img = new Image();
        img.onload = () => {
          if (cancelled) return;
          setInstant(performance.now() - started < 250);
          setSrc(list[i]!);
        };
        img.onerror = () => tryAt(i + 1);
        img.src = list[i]!;
      };
      tryAt(0);
    });
    return () => {
      cancelled = true;
    };
  }, [name, photoId]);

  return (
    <div
      className={`city-thumb ${className}`.trim()}
    >
      {photoId && (
        <AuthImage
          path={`/media/${photoId}/thumbnail?size=thumbnail`}
          alt=""
          className="city-thumb-photo city-thumb-own"
          eager
        />
      )}
      {!photoId && src && (
        <span
          className={`city-thumb-photo ${instant ? 'instant' : ''}`}
          style={{ backgroundImage: `url(${src})` }}
          aria-hidden="true"
        />
      )}
      {!photoId && !src && (
        <span className="city-thumb-flag">
          {countryCode ? <Flag code={countryCode} /> : '🏙️'}
        </span>
      )}
      {index >= 0 && <span className="city-thumb-badge">{index + 1}</span>}
    </div>
  );
}

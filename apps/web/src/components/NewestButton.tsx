import type { ReactNode } from 'react';
import { t } from '../i18n';
import { photoDay } from '../lib/photoDay';
import { Icon } from './Icon';
import './newest-button.css';

interface NewestPhoto {
  id: string;
  takenAt: string;
  takenAtLocal?: string | null;
}

/**
 * On a trip that is on, when there are photos since your last visit (lib/newestSeen): one button to the newest ones in the
 * timeline, with the three newest as small round photos at its start. On a shared trip it stands under the map, on the
 * trip page above Tijdlijn and Routeplanner (Mark).
 */
export function NewestButton<P extends NewestPhoto>({
  photos,
  renderFace,
  onGo,
}: {
  /** Oldest first, as the timeline has them. */
  photos: P[];
  /** One small photo: the shared page and the trip page each have their own way to a picture. */
  renderFace: (id: string) => ReactNode;
  /** To the newest photos in the timeline, with the day they were taken. */
  onGo: (day: string) => void;
}) {
  const newest = photos.slice(-3).reverse();
  if (newest.length === 0) return null;
  return (
    <button type="button" className="newest-button" onClick={() => onGo(photoDay(newest[0]!))}>
      <span className="newest-faces" aria-hidden="true">
        {newest.map((p) => (
          <span key={p.id} className="newest-face">
            {renderFace(p.id)}
          </span>
        ))}
      </span>
      <span className="newest-text">{t('share.newest.more')}</span>
      <Icon name="chevron-right" size={18} />
    </button>
  );
}

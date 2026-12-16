import { App as CapApp } from '@capacitor/app';
import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api } from '../api/client';
import { AuthImage } from './AuthImage';
import { tripCoverBg } from '../lib/colors';
import { isLocalMode } from '../lib/localMode';
import { isNativeApp } from '../lib/native';
import { Icon } from './Icon';
import { LogoMark } from './Logo';
import { t } from '../i18n';
import './invitepopup.css';

interface Invite {
  id: string;
  title: string;
  ownerName: string;
  /** The trip's cover, or its first photo; null while it has none. */
  coverId: string | null;
  /** The trip's own colour, for its card while there is no photo. Older servers leave it out. */
  color?: string | null;
}

/**
 * The trip as its own card shows it: the cover, or (most trips before they
 * start) its colour with the compass. While the cover is on its way only the
 * colour stands there, so the compass never flashes by before a photo.
 */
function InviteCover({ invite }: { invite: Invite }) {
  const [missing, setMissing] = useState(false);
  const photo = invite.coverId !== null && !missing;
  return (
    <div
      className={`invite-cover${photo ? ' has-photo' : ''}`}
      // Into the night blue like the apps' cards: white on a pale trip colour would not read.
      style={{ backgroundImage: `linear-gradient(145deg, rgb(27 36 64 / 0.12), rgb(27 36 64 / 0.55)), ${tripCoverBg(invite)}` }}
    >
      {photo ? (
        <AuthImage
          path={`/media/${invite.coverId}/thumbnail`}
          alt=""
          // A dialog over the page never scrolls into view, so the
          // lazy loader waited for ever and the frame stayed white.
          eager
          onMissing={() => setMissing(true)}
        />
      ) : (
        <Icon name="compass" size={30} />
      )}
    </div>
  );
}

/** Developer options open the real thing with made-up trips on it. */
export const INVITE_PREVIEW_EVENT = 'mms-invite-preview';

const PREVIEW_TITLES = [t('social.invite.preview.trip1'), t('social.invite.preview.trip2'), t('social.invite.preview.trip3')];
const PREVIEW_NAMES = ['Mark', 'Sanne', 'Joost'];

/**
 * With photos it borrows your own trips, covers and all, because a made-up
 * image id would only ever render as a broken frame. Without any trip that has
 * a photo, it falls back to the invented ones and says so by having none.
 */
export async function previewInvitePopup(count: number, withPhotos: boolean): Promise<void> {
  let real: { title: string; coverId: string }[] = [];
  if (withPhotos) {
    real = await api<{ title: string; resolvedCoverId: string | null }[]>('/trips')
      .then((trips) =>
        trips
          .filter((t) => t.resolvedCoverId)
          .map((t) => ({ title: t.title, coverId: t.resolvedCoverId! })),
      )
      .catch(() => []);
  }
  const made: Invite[] = Array.from({ length: count }, (_, i) => {
    const borrowed = real.length > 0 ? real[i % real.length]! : null;
    return {
      id: `preview-${i}`,
      title: borrowed?.title ?? PREVIEW_TITLES[i % PREVIEW_TITLES.length]!,
      ownerName: PREVIEW_NAMES[i % PREVIEW_NAMES.length]!,
      coverId: borrowed?.coverId ?? null,
    };
  });
  window.dispatchEvent(new CustomEvent(INVITE_PREVIEW_EVENT, { detail: made }));
}

/** The trips page listens and reads its list again: a trip you just joined belongs on it. */
export const TRIPS_CHANGED_EVENT = 'mms-trips-changed';

/**
 * Trips you were invited to, with Join and Decline for each.
 *
 * Being put on somebody's trip is an invitation: until you join, the trip is
 * not yours and nothing of yours (photos, route) goes into it. The invitations
 * stay on the server until answered, so this shows on every device and again
 * at the next launch when you choose Later.
 */
export function InvitePopup() {
  const [invites, setInvites] = useState<Invite[]>([]);
  /** Rows that were answered and are folding away. */
  const [leaving, setLeaving] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState<Set<string>>(new Set());
  const [failed, setFailed] = useState<string | null>(null);
  const [closing, setClosing] = useState(false);
  const [preview, setPreview] = useState(false);
  const shown = useRef(0);
  const joined = useRef<string[]>([]);
  const navigate = useNavigate();

  // Developer options put the real dialog on screen with invented trips, so it
  // can be looked at without being invited to anything.
  useEffect(() => {
    const onPreview = (e: Event) => {
      setPreview(true);
      const list = (e as CustomEvent<Invite[]>).detail;
      shown.current = list.length;
      joined.current = [];
      setInvites(list);
    };
    window.addEventListener(INVITE_PREVIEW_EVENT, onPreview);
    return () => window.removeEventListener(INVITE_PREVIEW_EVENT, onPreview);
  }, []);

  useEffect(() => {
    if (isLocalMode()) return;

    const check = () => {
      api<Invite[]>('/trips/invites')
        .then((list) => {
          // Never replace a list that is on screen: a row could be swapped out
          // from under a tap.
          setInvites((current) => {
            if (current.length > 0) return current;
            shown.current = list.length;
            joined.current = [];
            return list;
          });
        })
        .catch(() => undefined);
    };

    check();
    if (!isNativeApp()) return;
    // Being invited while the app sits in the background is the common case.
    const handle = CapApp.addListener('resume', check);
    return () => {
      void handle.then((h) => h.remove());
    };
  }, []);

  if (invites.length === 0) return null;

  const close = (goTo?: string) => {
    setClosing(true);
    window.setTimeout(() => {
      setInvites([]);
      setLeaving(new Set());
      setClosing(false);
      setPreview(false);
      if (goTo) navigate(goTo);
    }, 380);
  };

  const answer = async (invite: Invite, join: boolean) => {
    if (busy.has(invite.id) || leaving.has(invite.id)) return;
    setFailed(null);
    setBusy((b) => new Set(b).add(invite.id));
    try {
      if (!preview) {
        await api(`/trips/${invite.id}/invite/${join ? 'accept' : 'decline'}`, { method: 'POST' });
        if (join) window.dispatchEvent(new Event(TRIPS_CHANGED_EVENT));
      }
      if (join) joined.current.push(invite.id);
      // The row folds away; the others stay where they are and close up.
      setLeaving((l) => new Set(l).add(invite.id));
      window.setTimeout(() => {
        setInvites((list) => {
          const rest = list.filter((i) => i.id !== invite.id);
          if (rest.length === 0) {
            // Joined the one trip you were asked to: that is where you go next.
            const only = shown.current === 1 && joined.current.length === 1 && !preview;
            close(only ? `/trips/${joined.current[0]}` : undefined);
            return list;
          }
          return rest;
        });
      }, 320);
    } catch {
      setFailed(invite.id);
    } finally {
      setBusy((b) => {
        const next = new Set(b);
        next.delete(invite.id);
        return next;
      });
    }
  };

  return (
    <div
      className={`invite-backdrop ${closing ? 'closing' : ''}`}
      role="dialog"
      aria-modal="true"
      // Tapping beside it is the other way of saying Later.
      onClick={() => close()}
    >
      <div className="invite-card card" onClick={(e) => e.stopPropagation()}>
        <span className="invite-mark">
          <LogoMark size={40} />
        </span>
        <h3>{t('social.invite.title', { count: shown.current || invites.length })}</h3>
        <p className="invite-why">{t('social.invite.why')}</p>
        <ul className="invite-list">
          {invites.map((invite) => (
            <li key={invite.id} className={leaving.has(invite.id) ? 'leaving' : ''}>
              <div className="invite-fold">
                <div className="invite-row">
                  {/* The name gets the whole width; the answer sits under it: Decline
                      as plain words, Join as the button (Mark). */}
                  <div className="invite-trip">
                    <InviteCover invite={invite} />
                    <div className="invite-name">
                      <strong title={invite.title}>{invite.title}</strong>
                      <small className={failed === invite.id ? 'failed' : undefined}>
                        {failed === invite.id ? t('common.errorGeneric') : t('social.invite.by', { name: invite.ownerName })}
                      </small>
                    </div>
                  </div>
                  <div className="invite-answer">
                    <button
                      className="btn invite-plain"
                      disabled={busy.has(invite.id)}
                      onClick={() => void answer(invite, false)}
                    >
                      {t('social.invite.decline')}
                    </button>
                    <button
                      className="btn btn-primary"
                      disabled={busy.has(invite.id)}
                      onClick={() => void answer(invite, true)}
                    >
                      {t('social.invite.accept')}
                    </button>
                  </div>
                </div>
              </div>
            </li>
          ))}
        </ul>
        <div className="invite-actions">
          <button className="btn invite-plain" onClick={() => close()}>
            {t('social.invite.later')}
          </button>
        </div>
      </div>
    </div>
  );
}

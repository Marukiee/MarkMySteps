import { FormEvent, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { confirmModal } from './confirm';
import { api } from '../api/client';
import type { ShareLinkInfo } from '../api/types';
import { shareLinkUrl } from '../lib/native';
import { Icon } from './Icon';
import { t } from '../i18n';
import './share.css';

/**
 * The trip's public links.
 *
 * The owner makes and revokes them; a travel companion sees the same list and
 * can hand a link on, including the password that goes with it, because they
 * are on the trip the link is about.
 */
const COUNT_KEY = 'mms.sharelinks.';

/**
 * How many links this browser saw for this trip last time.
 *
 * One, if it has never looked: every trip that has a share panel worth waiting
 * for has at least one link, and a single placeholder is the smallest honest
 * guess.
 */
function placeholderCount(tripId: string): number {
  try {
    const raw = Number(localStorage.getItem(`${COUNT_KEY}${tripId}`));
    if (Number.isFinite(raw) && raw > 0) return Math.min(4, raw);
  } catch {
    /* fall through */
  }
  return 1;
}

export function SharePanel({ tripId, ownerView }: { tripId: string; ownerView: boolean }) {
  // `null` is "we do not know yet", which is a different thing from "there are
  // none" — and telling somebody on a slow connection that their trip has no
  // links, seconds before two of them appear, is the wrong answer twice.
  const [links, setLinks] = useState<ShareLinkInfo[] | null>(null);
  const [password, setPassword] = useState('');
  const [copied, setCopied] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  // A link being revoked stays in the list until its exit animation is done,
  // so the row collapses instead of blinking out from under your thumb.
  const [leaving, setLeaving] = useState<string[]>([]);

  useEffect(() => {
    api<ShareLinkInfo[]>(`/trips/${tripId}/share`)
      .then((list) => {
        setLinks(list);
        // So the next visit can hold the right amount of space open.
        try {
          localStorage.setItem(`${COUNT_KEY}${tripId}`, String(list.length));
        } catch {
          /* storage off: the placeholder count falls back to one */
        }
      })
      .catch(() => setLinks([]));
  }, [tripId]);

  // A ref, not state: a double tap or a second Enter arrives before React has
  // re-rendered, and each would otherwise make its own public link.
  const creating = useRef(false);

  async function createLink(event: FormEvent) {
    event.preventDefault();
    if (creating.current) return;
    creating.current = true;
    setError(null);
    try {
      const link = await api<ShareLinkInfo>(`/trips/${tripId}/share`, {
        method: 'POST',
        body: password ? { password } : {},
      });
      setLinks((current) => [link, ...(current ?? [])]);
      setPassword('');
    } catch (err) {
      setError(err instanceof Error ? err.message : t('share.panel.createFailed'));
    } finally {
      creating.current = false;
    }
  }

  async function removeLink(id: string) {
    await api(`/trips/${tripId}/share/${id}`, { method: 'DELETE' });
    setLeaving((current) => [...current, id]);
    window.setTimeout(() => {
      setLinks((current) => (current ?? []).filter((l) => l.id !== id));
      setLeaving((current) => current.filter((x) => x !== id));
    }, 260);
  }

  async function revealPassword(id: string) {
    return api<{ password: string | null; recoverable: boolean }>(
      `/trips/${tripId}/share/${id}/password`,
    );
  }

  async function savePassword(id: string, value: string | null) {
    const updated = await api<ShareLinkInfo>(`/trips/${tripId}/share/${id}`, {
      method: 'PATCH',
      body: { password: value },
    });
    setLinks((current) => (current ?? []).map((l) => (l.id === id ? updated : l)));
  }

  function copy(link: ShareLinkInfo) {
    const url = shareLinkUrl(link.url);
    const flash = () => {
      setCopied(link.id);
      window.setTimeout(() => setCopied(null), 1600);
    };
    // navigator.clipboard is undefined over plain http and in some WebViews;
    // without this the copy button silently did nothing there.
    if (navigator.clipboard?.writeText) {
      void navigator.clipboard.writeText(url).then(flash).catch(() => legacyCopy(url, flash));
    } else {
      legacyCopy(url, flash);
    }
  }

  const loading = links === null;
  // A companion gets the panel only once there is something in it: an empty
  // "Delen" heading with nothing under it reads as a broken feature, while the
  // owner needs the empty state to make the first link from. While the answer
  // is still on its way, a companion gets the placeholders — the panel
  // disappearing and then reappearing is worse than either.
  if (!loading && links.length === 0 && !ownerView) return null;

  return (
    <section className="share-panel">
      <h2 className="trip-side-heading">{t('common.share')}</h2>
      <p className="muted share-hint">
        {ownerView
          ? t('share.panel.hintOwner')
          : t('share.panel.hintCompanion')}
      </p>

      {loading &&
        Array.from({ length: placeholderCount(tripId) }, (_, i) => (
          <div className="share-link share-link-skel" key={i} aria-hidden="true">
            <span className="share-skel-line" />
            <span className="share-skel-btn" />
            <span className="share-skel-btn" />
          </div>
        ))}

      {(links ?? []).map((link) => (
        <ShareLinkRow
          key={link.id}
          link={link}
          leaving={leaving.includes(link.id)}
          copied={copied === link.id}
          onCopy={() => copy(link)}
          onSavePassword={(value) => savePassword(link.id, value)}
          onRemove={() => removeLink(link.id)}
          onReveal={() => revealPassword(link.id)}
        />
      ))}

      {ownerView && (
        <form className="share-create" onSubmit={createLink}>
          <div className="share-create-field">
            <input
              type="text"
              placeholder={t('share.panel.passwordPlaceholder')}
              autoComplete="off"
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
            {/* Typed something and changed your mind: the cross sits inside the
                field, where what it clears is. */}
            {password && (
              <button
                type="button"
                className="share-clear"
                aria-label={t('share.panel.clearPassword')}
                onClick={() => setPassword('')}
              >
                <Icon name="close" size={14} />
              </button>
            )}
          </div>
          <button className="btn btn-ghost">
            <Icon name="plus" size={16} /> {t('share.panel.newLink')}
          </button>
        </form>
      )}
      {error && <p className="error-text">{error}</p>}
    </section>
  );
}

/**
 * One link, and everything you can do to it.
 *
 * The URL is written as a link rather than as grey monospace: it is the one
 * thing on this row you might want to open, and it read as disabled text.
 * Everything that is not "copy this" now lives behind the cog, because
 * revoking used to be a bin icon sitting one thumb-width from the button you
 * actually press.
 */
function ShareLinkRow({
  link,
  leaving,
  copied,
  onCopy,
  onSavePassword,
  onRemove,
  onReveal,
}: {
  link: ShareLinkInfo;
  leaving: boolean;
  copied: boolean;
  onCopy: () => void;
  onSavePassword: (password: string | null) => Promise<void>;
  onRemove: () => Promise<void>;
  onReveal: () => Promise<{ password: string | null; recoverable: boolean }>;
}) {
  const [menu, setMenu] = useState(false);
  const [menuClosing, setMenuClosing] = useState(false);
  const [editing, setEditing] = useState(false);
  const [value, setValue] = useState('');
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<string | null>(null);
  // The password, once it has been asked for. `null` inside the object means
  // the link predates recoverable passwords.
  const [secret, setSecret] = useState<{ password: string | null } | null>(null);
  const [secretCopied, setSecretCopied] = useState(false);
  const wrapRef = useRef<HTMLDivElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  // Upward when there is no room for the menu under the link (above the bar at
  // the bottom of a phone) and there is room above it, as the member menu does.
  const [menuUp, setMenuUp] = useState(false);
  useLayoutEffect(() => {
    const wrap = wrapRef.current;
    const el = menuRef.current;
    if (!menu || !wrap || !el) {
      setMenuUp(false);
      return;
    }
    const at = wrap.getBoundingClientRect();
    const bar = document.querySelector('.bottomnav:not(.tucked) .bottomnav-bar')?.getBoundingClientRect().top;
    const floor = Math.min(window.innerHeight, bar ?? window.innerHeight);
    const need = el.offsetHeight + 12;
    setMenuUp(at.bottom + need > floor && at.top - need > 0);
  }, [menu, editing, secret]);

  function closeMenu() {
    if (menuClosing) return;
    setMenuClosing(true);
    window.setTimeout(() => {
      setMenu(false);
      setMenuClosing(false);
      setEditing(false);
      setValue('');
      setFailed(null);
      // The password goes back in the drawer with the menu. Leaving it on
      // screen for the next open would put it in front of whoever picks the
      // phone up after you.
      setSecret(null);
      setSecretCopied(false);
    }, 140);
  }

  // A tap anywhere else puts the menu away, the same as the other popovers on
  // this page. Bound while open only, so it costs nothing the rest of the time.
  useEffect(() => {
    if (!menu) return;
    const away = (e: MouseEvent) => {
      if (!wrapRef.current?.contains(e.target as Node)) closeMenu();
    };
    const escape = (e: KeyboardEvent) => e.key === 'Escape' && closeMenu();
    document.addEventListener('mousedown', away);
    document.addEventListener('keydown', escape);
    return () => {
      document.removeEventListener('mousedown', away);
      document.removeEventListener('keydown', escape);
    };
  });

  async function submitPassword(event: FormEvent) {
    event.preventDefault();
    setFailed(null);
    setBusy(true);
    try {
      await onSavePassword(value);
      closeMenu();
    } catch (err) {
      setFailed(err instanceof Error ? err.message : t('share.link.saveFailed'));
    } finally {
      setBusy(false);
    }
  }

  async function clearPassword() {
    setBusy(true);
    try {
      await onSavePassword(null);
      closeMenu();
    } catch (err) {
      setFailed(err instanceof Error ? err.message : t('share.link.saveFailed'));
    } finally {
      setBusy(false);
    }
  }

  async function reveal() {
    setFailed(null);
    setBusy(true);
    try {
      const answer = await onReveal();
      setSecret({ password: answer.recoverable ? answer.password : null });
    } catch (err) {
      setFailed(err instanceof Error ? err.message : t('share.link.fetchFailed'));
    } finally {
      setBusy(false);
    }
  }

  function copySecret(password: string) {
    const flash = () => {
      setSecretCopied(true);
      window.setTimeout(() => setSecretCopied(false), 1600);
    };
    if (navigator.clipboard?.writeText) {
      void navigator.clipboard.writeText(password).then(flash).catch(() => legacyCopy(password, flash));
    } else {
      legacyCopy(password, flash);
    }
  }

  async function revoke() {
    closeMenu();
    const ok = await confirmModal({
      title: t('share.link.revokeTitle'),
      body: t('share.link.revokeBody'),
      confirmLabel: t('share.link.revokeConfirm'),
      danger: true,
    });
    if (ok) await onRemove();
  }

  const shown = shareLinkUrl(link.url).replace(/^https?:\/\//, '');

  return (
    <div ref={wrapRef} className={`share-link card ${leaving ? 'leaving' : ''}`}>
      <a
        className="share-url"
        href={shareLinkUrl(link.url)}
        target="_blank"
        rel="noreferrer"
        title={shown}
      >
        {shown}
      </a>
      {link.hasPassword && (
        <span className="share-lock" title={t('share.link.hasPassword')}>
          <Icon name="lock" size={13} />
        </span>
      )}
      <button className="btn btn-primary share-btn" onClick={onCopy}>
        {copied ? (
          <>
            <Icon name="check" size={15} /> {t('share.link.copied')}
          </>
        ) : (
          t('share.link.copy')
        )}
      </button>
      <button
        type="button"
        className={`share-cog ${menu && !menuClosing ? 'open' : ''}`}
        aria-label={t('share.link.settings')}
        aria-expanded={menu && !menuClosing}
        onClick={() => (menu ? closeMenu() : setMenu(true))}
      >
        <Icon name="gear" size={16} />
      </button>

      {menu && (
        <div ref={menuRef} className={`share-menu card ${menuUp ? 'up' : ''} ${menuClosing ? 'closing' : ''}`}>
          {editing ? (
            <form className="share-menu-form" onSubmit={submitPassword}>
              <label htmlFor={`sp-${link.id}`}>
                {link.hasPassword ? t('share.link.newPassword') : t('share.link.password')}
              </label>
              <div className="share-menu-pw">
                <input
                  id={`sp-${link.id}`}
                  type="text"
                  autoFocus
                  minLength={4}
                  required
                  autoComplete="off"
                  autoCapitalize="none"
                  autoCorrect="off"
                  spellCheck={false}
                  value={value}
                  onChange={(e) => setValue(e.target.value)}
                />
                {value && (
                  <button
                    type="button"
                    className="share-clear share-clear-inline"
                    aria-label={t('share.link.clear')}
                    onClick={() => setValue('')}
                  >
                    <Icon name="close" size={14} />
                  </button>
                )}
              </div>
              <div className="share-menu-actions">
                <button type="button" className="btn btn-ghost" onClick={() => setEditing(false)}>
                  {t('common.back')}
                </button>
                <button className="btn btn-primary" disabled={busy}>
                  {t('common.save')}
                </button>
              </div>
              {failed && <p className="error-text">{failed}</p>}
            </form>
          ) : (
            <>
              {/* Whoever is on the trip may read the password back: the link is
                  already out there, and resetting it to remember what it was
                  would lock out everyone who has it. */}
              {link.hasPassword &&
                (secret ? (
                  <div className="share-secret">
                    {secret.password === null ? (
                      <p className="share-secret-gone">
                        {t('share.link.passwordGone')}
                        {link.canManage ? ` ${t('share.link.passwordGoneSetNew')}` : ''}
                      </p>
                    ) : (
                      <button
                        type="button"
                        className="share-secret-value"
                        title={t('share.link.copyPassword')}
                        onClick={() => copySecret(secret.password!)}
                      >
                        <code>{secret.password}</code>
                        <Icon name={secretCopied ? 'check' : 'share'} size={14} />
                      </button>
                    )}
                  </div>
                ) : (
                  <button type="button" disabled={busy} onClick={() => void reveal()}>
                    <Icon name="eye" size={15} />
                    {t('share.link.showPassword')}
                  </button>
                ))}
              {link.canManage && (
                <>
                  <button type="button" onClick={() => setEditing(true)}>
                    <Icon name="lock" size={15} />
                    {link.hasPassword ? t('share.link.changePassword') : t('share.link.setPassword')}
                  </button>
                  {link.hasPassword && (
                    <button type="button" disabled={busy} onClick={() => void clearPassword()}>
                      <Icon name="close" size={15} />
                      {t('share.link.removePassword')}
                    </button>
                  )}
                  <button type="button" className="share-menu-danger" onClick={() => void revoke()}>
                    <Icon name="trash" size={15} />
                    {t('share.link.revoke')}
                  </button>
                </>
              )}
              {failed && <p className="error-text">{failed}</p>}
            </>
          )}
        </div>
      )}
    </div>
  );
}

/** Clipboard fallback for contexts without navigator.clipboard. */
function legacyCopy(text: string, done: () => void): void {
  const field = document.createElement('textarea');
  field.value = text;
  field.setAttribute('readonly', '');
  field.style.position = 'fixed';
  field.style.opacity = '0';
  document.body.appendChild(field);
  field.select();
  try {
    document.execCommand('copy');
    done();
  } catch {
    /* nothing we can do, the URL is on screen to copy by hand */
  }
  field.remove();
}

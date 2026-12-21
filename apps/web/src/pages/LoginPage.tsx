import { FormEvent, useState } from 'react';
import { Icon } from '../components/Icon';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { getServerBase, setServerBase } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import { DEFAULT_SERVER_URL } from '../config';
import { isNative } from '../tracking/tracker';
import { signInProblem } from '../lib/twoFactor';
import { LocalModeSheet } from '../components/LocalModeSheet';
import { CodeBoxes } from '../components/CodeBoxes';
import { LogoMark } from '../components/Logo';
import { PasswordInput } from '../components/PasswordInput';
import { PasswordStrength } from '../components/PasswordStrength';
import { LANGUAGES, getLang, setLangSetting, t } from '../i18n';
import './login.css';
import NameInput from '../components/NameInput';
import { NAME_LIMITS } from '../lib/nameLimits';

/**
 * A soft nine-sided cookie (Material's Cookie9Sided), drawn once: the shape
 * the compass sits in, turning slowly.
 */
const COOKIE_PATH = (() => {
  const n = 9;
  const pts: string[] = [];
  for (let i = 0; i <= 360; i++) {
    const a = (i / 360) * Math.PI * 2;
    const r = 46 + 4 * Math.cos(n * a);
    pts.push(`${(50 + r * Math.cos(a)).toFixed(2)} ${(50 + r * Math.sin(a)).toFixed(2)}`);
  }
  return `M${pts.join('L')}Z`;
})();

export function LoginPage() {
  const { login, loginMfa, register, startLocalMode } = useAuth();
  const navigate = useNavigate();
  // Opened from developer options to look at the screen. Everything on it works
  // except starting local mode, which would sign the tester out of the server
  // they are testing from.
  const [params] = useSearchParams();
  const preview = params.get('preview') === '1';
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [server, setServer] = useState(getServerBase());
  const [email, setEmail] = useState('');
  const [username, setUsername] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [localInfo, setLocalInfo] = useState(false);
  const [note, setNote] = useState<string | null>(null);
  // Set once the password was right for an account that also has an
  // authenticator app: the screen then asks for the code instead.
  const [mfaToken, setMfaToken] = useState<string | null>(null);
  const [code, setCode] = useState('');
  const [recovery, setRecovery] = useState(false);
  // The server is set once and rarely changed: one line you can tap, a field
  // only then.
  const [editServer, setEditServer] = useState(() => !getServerBase().trim());

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      if (isNative()) setServerBase(server.trim() || DEFAULT_SERVER_URL);
      if (mode === 'login') {
        const challenge = await login(email, password);
        if (challenge) {
          setMfaToken(challenge.mfaToken);
          return;
        }
      } else {
        await register(email, username, displayName, password);
      }
      navigate('/');
    } catch (err) {
      setError(signInProblem(err, t('common.errorGeneric')));
    } finally {
      setBusy(false);
    }
  }

  async function submitCode(event?: FormEvent, value: string = code) {
    event?.preventDefault();
    if (!mfaToken || busy) return;
    setBusy(true);
    setError(null);
    try {
      await loginMfa(mfaToken, value.trim());
      navigate('/');
    } catch (err) {
      // The token only lives a few minutes; once it is gone the password has to
      // be given again, and staying on a screen that can no longer work helps nobody.
      if (err instanceof Error && err.message === 'Sign in again') setMfaToken(null);
      setError(signInProblem(err, t('auth.mfa.wrong')));
      setCode('');
    } finally {
      setBusy(false);
    }
  }

  function leaveCodeStep() {
    setMfaToken(null);
    setCode('');
    setRecovery(false);
    setError(null);
    // The password is not kept around for the next person.
    setPassword('');
  }

  return (
    <div className="login-shell">
      <div className="login-hero">
        {/* No globe: the brand on its own, the compass in a soft cookie shape
            that turns slowly, the name and one line. */}
        <div className="login-medal" aria-hidden="true">
          <svg className="login-cookie" viewBox="0 0 100 100">
            <path d={COOKIE_PATH} />
          </svg>
          <LogoMark size={58} />
        </div>
        <h1>MarkMySteps</h1>
        <p>{t('auth.login.tagline')}</p>
      </div>

      {mfaToken ? (
        <>
        {/* Back to the first step: a round button top left, as on Android, not words in the card. */}
        <button type="button" className="round-back login-back" aria-label={t('common.back')} onClick={leaveCodeStep}>
          <Icon name="arrow-left" size={22} />
        </button>
        <form className="card login-card fade-in" onSubmit={(e) => void submitCode(e)}>
          <h2 className="login-code-title">{t('auth.mfa.title')}</h2>
          <p className="muted">
            {recovery
              ? t('auth.mfa.recoveryHint')
              : t('auth.mfa.appHint')}
          </p>
          <div className="field">
            <label htmlFor="mfa-code">{recovery ? t('auth.mfa.recoveryLabel') : t('auth.mfa.codeLabel')}</label>
            {recovery ? (
              <input
                id="mfa-code"
                required
                autoFocus
                autoComplete="one-time-code"
                autoCapitalize="characters"
                spellCheck={false}
                maxLength={24}
                placeholder="XXXX-XXXX-XXXX-XXXX"
                value={code}
                onChange={(e) => setCode(e.target.value)}
              />
            ) : (
              // Six boxes; the sixth digit is a complete code, no need for another tap.
              <CodeBoxes
                id="mfa-code"
                autoFocus
                value={code}
                onChange={setCode}
                onComplete={(value) => void submitCode(undefined, value)}
              />
            )}
          </div>
          {error && <p className="error-text">{error}</p>}
          <button className="btn btn-primary" disabled={busy}>
            {busy ? t('auth.login.wait') : t('auth.mfa.continue')}
          </button>
          {/* An underlined link under the main button, as on Android (Mark, 16 dec). */}
          <button
            type="button"
            className="login-nolink"
            onClick={() => {
              setRecovery((r) => !r);
              setCode('');
              setError(null);
            }}
          >
            {recovery ? t('auth.mfa.useApp') : t('auth.mfa.useRecovery')}
          </button>
        </form>
        </>
      ) : (
      <form className="card login-card fade-in" onSubmit={submit}>
        {isNative() &&
          (editServer ? (
            <div className="field login-server-field">
              <label htmlFor="server">{t('auth.login.server')}</label>
              <input
                id="server"
                type="url"
                autoFocus={!!getServerBase().trim()}
                placeholder={DEFAULT_SERVER_URL}
                value={server}
                onChange={(e) => setServer(e.target.value)}
              />
              <span className="muted">{t('auth.login.serverHint')}</span>
            </div>
          ) : (
            <button type="button" className="login-server-line" onClick={() => setEditServer(true)}>
              <Icon name="globe" size={20} className="login-server-icon" />
              <span className="login-server-text">
                <small>{t('auth.login.server')}</small>
                <span>{server.replace(/^https?:\/\//, '')}</span>
              </span>
              <Icon name="pencil" size={18} />
            </button>
          ))}

        <div className="field">
          {/* Logging in takes either; making an account takes the address and
              asks for the name separately. The label changed in one frame,
              which read as a glitch: the two swap over instead. */}
          <label htmlFor="email" className="login-label-swap">
            <span key={mode}>{mode === 'login' ? t('auth.login.identifier') : t('auth.login.email')}</span>
          </label>
          <input
            id="email"
            type={mode === 'login' ? 'text' : 'email'}
            required
            autoComplete={mode === 'login' ? 'username' : 'email'}
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />
        </div>

        {/* Grows and shrinks with the tab rather than snapping: the two extra
            fields used to appear and disappear in one frame. */}
        <div className="login-extra" data-open={mode === 'register'}>
          <div className="login-extra-inner">
            <div className="field">
              <label htmlFor="username">{t('auth.login.username')}</label>
              <NameInput
                id="username"
                limit={NAME_LIMITS.username}
                required={mode === 'register'}
                disabled={mode !== 'register'}
                pattern="[a-zA-Z0-9._\-]{3,20}"
                autoComplete="username"
                placeholder={t('auth.login.usernamePlaceholder')}
                value={username}
                onValue={setUsername}
              />
              <span className="muted">{t('auth.login.usernameHint')}</span>
            </div>
            <div className="field">
              <label htmlFor="name">{t('auth.login.name')}</label>
              <NameInput
                id="name"
                limit={NAME_LIMITS.person}
                required={mode === 'register'}
                disabled={mode !== 'register'}
                autoComplete="name"
                value={displayName}
                onValue={setDisplayName}
              />
            </div>
          </div>
        </div>

        <div className="field">
          <label htmlFor="password">{t('auth.login.password')}</label>
          <PasswordInput
            id="password"
            required
            // Only for a new one: a password you already have is the server's to judge, whatever its length.
            minLength={mode === 'register' ? 10 : undefined}
            autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          {/* Only when making one: judging the password you already have is
              noise, and on a login screen it would be a hint to a shoulder. */}
          <PasswordStrength
            password={password}
            personal={[username, displayName, email.split('@')[0] ?? '']}
            open={mode === 'register'}
          />
          <span className="login-hint" data-open={mode === 'register'}>
            <span>{t('auth.login.passwordHint')}</span>
          </span>
        </div>

        {error && <p className="error-text">{error}</p>}

        <button className="btn btn-primary" disabled={busy}>
          <span key={mode} className="login-submit-face">
            {busy
              ? t('auth.login.wait')
              : mode === 'login'
                ? t('auth.login.signIn')
                : t('auth.login.createAccount')}
          </span>
        </button>

        {note && <p className="muted login-note">{note}</p>}
      </form>
      )}

      {/* The other ways in: make an account (or back to signing in), or keep
          everything on this device. Two tonal pills joined as one group. */}
      {!mfaToken && (
        <div className="login-ways" role="group">
          <button
            type="button"
            className="login-way"
            onClick={() => {
              setMode(mode === 'login' ? 'register' : 'login');
              setError(null);
            }}
          >
            <span key={mode}>
              {mode === 'login' ? t('auth.login.createAccount') : t('auth.login.signIn')}
            </span>
          </button>
          <button
            type="button"
            className="login-way"
            onClick={() => setLocalInfo(true)}
            aria-label={t('auth.login.noServer')}
          >
            {t('auth.login.noServerShort')}
          </button>
        </div>
      )}

      {/* Someone the phone's language guessed wrong for has to be able to put
          it right before signing in, so the two names stay out of the way
          under the card instead of being tucked inside settings. */}
      <div className="login-lang" role="group" aria-label={t('app.language.title')}>
        {LANGUAGES.map((l) => (
          <button
            key={l.id}
            type="button"
            lang={l.id}
            className={l.id === getLang() ? 'active' : ''}
            aria-pressed={l.id === getLang()}
            onClick={() => l.id !== getLang() && setLangSetting(l.id)}
          >
            {l.name}
          </button>
        ))}
      </div>

      {localInfo && (
        <LocalModeSheet
          onClose={() => setLocalInfo(false)}
          onContinue={() => {
            setLocalInfo(false);
            if (preview) {
              setNote(t('auth.login.previewNote'));
              return;
            }
            startLocalMode();
            navigate('/', { replace: true });
          }}
        />
      )}
    </div>
  );
}

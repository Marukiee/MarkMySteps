import { createRoot } from 'react-dom/client';
import { useEffect, useRef, useState } from 'react';
import { t } from '../i18n';
import { tr } from '../i18n/rich';
import { CodeOrRecovery } from './CodeBoxes';
import { Icon } from './Icon';
import { confirmNatively, nativeAlertsAvailable } from '../lib/nativeAlert';
import {
  fillNativeMenu,
  nativeMenusAvailable,
  showNativeMenu,
  type NativeMenuItem,
} from '../lib/nativeMenu';
import './confirm.css';

interface ConfirmOptions {
  title: string;
  body?: string;
  confirmLabel?: string;
  cancelLabel?: string;
  /** Style the confirm button as destructive (red). */
  danger?: boolean;
  /**
   * Makes the user type this exactly before the confirm button works.
   *
   * For the deletions there is no undo for: a trip takes its route, its photo
   * links and its notes with it, and "are you sure" is answered yes by reflex.
   * Typing the name cannot be done by reflex.
   */
  typeToConfirm?: string;
}

/**
 * Imperative, promise-based confirm — a themed in-app dialog that replaces the
 * browser's native window.confirm. `await confirmModal({...})` → true/false.
 * On the iPhone it is the system's own alert instead.
 */
export function confirmModal(options: ConfirmOptions): Promise<boolean> {
  if (nativeAlertsAvailable()) {
    // The plugin could not show itself: the page's dialog can.
    return confirmNatively(options).catch(() => webConfirm(options));
  }
  return webConfirm(options);
}

function webConfirm(options: ConfirmOptions): Promise<boolean> {
  return new Promise((resolve) => {
    const host = document.createElement('div');
    document.body.appendChild(host);
    const root = createRoot(host);
    const done = (result: boolean) => {
      root.unmount();
      host.remove();
      resolve(result);
    };
    root.render(<ConfirmDialog options={options} onDone={done} />);
  });
}

function ConfirmDialog({ options, onDone }: { options: ConfirmOptions; onDone: (r: boolean) => void }) {
  const [closing, setClosing] = useState(false);
  const [typed, setTyped] = useState('');
  const needsTyping = !!options.typeToConfirm;
  const matches = !needsTyping || typed.trim() === options.typeToConfirm;

  const close = (result: boolean) => {
    if (result && !matches) return;
    setClosing(true);
    window.setTimeout(() => onDone(result), 180);
  };

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close(false);
      if (e.key === 'Enter') close(true);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div
      className={`confirm-backdrop ${closing ? 'closing' : ''}`}
      onClick={() => close(false)}
      role="dialog"
      aria-modal="true"
    >
      <div className="confirm-card card" onClick={(e) => e.stopPropagation()}>
        <h3>{options.title}</h3>
        {options.body && <p className="muted">{options.body}</p>}
        {needsTyping && (
          <div className="field confirm-type">
            <label htmlFor="confirm-type">
              {tr(
                'ui.confirm.typeToConfirm',
                { b: (s) => <strong>{s}</strong> },
                { text: options.typeToConfirm ?? '' },
              )}
            </label>
            <input
              id="confirm-type"
              autoFocus
              autoComplete="off"
              autoCorrect="off"
              spellCheck={false}
              value={typed}
              onChange={(e) => setTyped(e.target.value)}
            />
          </div>
        )}
        <div className="confirm-actions">
          <button className="btn btn-ghost" onClick={() => close(false)}>
            {options.cancelLabel ?? t('common.cancel')}
          </button>
          <button
            className={`btn ${options.danger ? 'btn-danger' : 'btn-primary'}`}
            autoFocus={!needsTyping}
            disabled={!matches}
            onClick={() => close(true)}
          >
            {options.confirmLabel ?? t('ui.confirm.confirm')}
          </button>
        </div>
      </div>
    </div>
  );
}


interface PromptOptions {
  title: string;
  body?: string;
  /** The label above the field. */
  label: string;
  confirmLabel?: string;
  cancelLabel?: string;
  /** The confirm button stays off until the answer is at least this long. */
  minLength?: number;
  /** Says what minLength asks, under the field; it ticks once that is met. */
  minHint?: string;
  /** A button beside the field that fills it in, such as a made-up password. */
  suggest?: { label: string; make: () => string };
  /** A password: typed hidden, filled in by a password manager, and given back exactly as typed. */
  secret?: boolean;
  /** A code from an authenticator app (or a recovery code): offered by the phone's code autofill. */
  oneTimeCode?: boolean;
  /** Something that cannot be undone: the button is red. */
  danger?: boolean;
}

/**
 * The same dialog with a field to fill in, instead of the browser's own
 * window.prompt: a grey system box with a bare line to type on and its own
 * buttons, nothing like the rest of the app. Resolves with what was typed,
 * trimmed, or null when it is dismissed.
 */
export function promptModal(options: PromptOptions): Promise<string | null> {
  return new Promise((resolve) => {
    const host = document.createElement('div');
    document.body.appendChild(host);
    const root = createRoot(host);
    const done = (result: string | null) => {
      root.unmount();
      host.remove();
      resolve(result);
    };
    root.render(<PromptDialog options={options} onDone={done} />);
  });
}

function PromptDialog({ options, onDone }: { options: PromptOptions; onDone: (r: string | null) => void }) {
  const [closing, setClosing] = useState(false);
  const [value, setValue] = useState('');
  // A code from the app as six boxes, or a recovery code after the switch.
  const [recovery, setRecovery] = useState(false);
  const field = useRef<HTMLInputElement>(null);
  const answer = options.secret ? value : value.trim();
  const long = answer.length >= (options.minLength ?? 1);

  const close = (result: string | null) => {
    setClosing(true);
    window.setTimeout(() => onDone(result), 180);
  };

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close(null);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div
      className={`confirm-backdrop ${closing ? 'closing' : ''}`}
      onClick={() => close(null)}
      role="dialog"
      aria-modal="true"
      aria-labelledby="prompt-title"
    >
      <form
        className="confirm-card card"
        onClick={(e) => e.stopPropagation()}
        onSubmit={(e) => {
          e.preventDefault();
          if (long) close(answer);
        }}
      >
        <h3 id="prompt-title">{options.title}</h3>
        {options.body && <p className="muted">{options.body}</p>}
        {options.oneTimeCode ? (
          <CodeOrRecovery
            id="prompt-input"
            label={options.label}
            value={value}
            onChange={setValue}
            recovery={recovery}
            onRecovery={setRecovery}
            autoFocus
          />
        ) : (
        <div className="field prompt-field">
          <label htmlFor="prompt-input">{options.label}</label>
          <div className="prompt-row">
            <input
              id="prompt-input"
              ref={field}
              autoFocus
              type={options.secret ? 'password' : 'text'}
              autoComplete={options.secret ? 'current-password' : 'off'}
              autoCapitalize="off"
              autoCorrect="off"
              spellCheck={false}
              value={value}
              onChange={(e) => setValue(e.target.value)}
            />
            {options.suggest && (
              <button
                type="button"
                className="btn btn-ghost"
                onClick={() => {
                  setValue(options.suggest!.make());
                  field.current?.focus();
                }}
              >
                {options.suggest.label}
              </button>
            )}
          </div>
          {options.minHint && (
            <span className={`prompt-hint ${long ? 'met' : ''}`}>
              <Icon name="check" size={13} />
              {options.minHint}
            </span>
          )}
        </div>
        )}
        <div className="confirm-actions">
          <button type="button" className="btn btn-ghost" onClick={() => close(null)}>
            {options.cancelLabel ?? t('common.cancel')}
          </button>
          <button type="submit" className={`btn ${options.danger ? 'btn-danger' : 'btn-primary'}`} disabled={!long}>
            {options.confirmLabel ?? t('ui.confirm.confirm')}
          </button>
        </div>
      </form>
    </div>
  );
}

/** One thing you can do from a choice dialog. */
export interface ChoiceOption {
  /** Returned by `chooseModal` when this one is picked. */
  id: string;
  label: string;
  /** A line under the label, when the label alone does not say enough. */
  hint?: string;
  danger?: boolean;
  /** The one drawn as the primary button. */
  primary?: boolean;
}

/**
 * The same dialog, but with more than one way out.
 *
 * A long press on a straight stretch of route can mean two different things —
 * draw it over the roads, or take the line away — and a yes/no box can only
 * ask one of them. Resolves with the chosen id, or null when it is dismissed.
 */
export function chooseModal(options: {
  title: string;
  body?: string;
  choices: ChoiceOption[];
  /**
   * Choices that depend on an answer from the server.
   *
   * The dialog opens on what is already known and these drop in underneath
   * when they arrive. Waiting for the round trip before showing anything made
   * a long press feel like a press that had not registered, and people pressed
   * again.
   */
  more?: Promise<ChoiceOption[]>;
  cancelLabel?: string;
  /**
   * Where the finger was, on the screen. On the iPhone the choices then open
   * right there as the system menu, the hints as its second lines and the
   * late ones behind its loading row.
   */
  at?: { x: number; y: number };
}): Promise<string | null> {
  if (options.at && nativeMenusAvailable()) {
    // This iOS cannot open a menu itself: the page's dialog can.
    return chooseNatively(options, options.at).catch(() => webChoose(options));
  }
  return webChoose(options);
}

function chooseNatively(
  options: { title: string; choices: ChoiceOption[]; more?: Promise<ChoiceOption[]> },
  at: { x: number; y: number },
): Promise<string | null> {
  const item = (choice: ChoiceOption): NativeMenuItem => ({
    id: choice.id,
    title: choice.label,
    subtitle: choice.hint,
    destructive: choice.danger,
  });
  options.more?.then(
    (extra) => fillNativeMenu(extra.map(item)),
    () => fillNativeMenu([]),
  );
  return showNativeMenu(at, [options.choices.map(item)], options.title, !!options.more);
}

function webChoose(options: {
  title: string;
  body?: string;
  choices: ChoiceOption[];
  more?: Promise<ChoiceOption[]>;
  cancelLabel?: string;
}): Promise<string | null> {
  return new Promise((resolve) => {
    const host = document.createElement('div');
    document.body.appendChild(host);
    const root = createRoot(host);
    const done = (result: string | null) => {
      root.unmount();
      host.remove();
      resolve(result);
    };
    root.render(<ChoiceDialog options={options} onDone={done} />);
  });
}

function ChoiceDialog({
  options,
  onDone,
}: {
  options: {
    title: string;
    body?: string;
    choices: ChoiceOption[];
    more?: Promise<ChoiceOption[]>;
    cancelLabel?: string;
  };
  onDone: (r: string | null) => void;
}) {
  const [closing, setClosing] = useState(false);
  const [late, setLate] = useState<ChoiceOption[]>([]);

  useEffect(() => {
    let live = true;
    options.more?.then((extra) => live && setLate(extra)).catch(() => undefined);
    return () => {
      live = false;
    };
  }, [options.more]);

  const close = (result: string | null) => {
    setClosing(true);
    window.setTimeout(() => onDone(result), 180);
  };

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close(null);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div
      className={`confirm-backdrop ${closing ? 'closing' : ''}`}
      onClick={() => close(null)}
      role="dialog"
      aria-modal="true"
    >
      <div className="confirm-card card" onClick={(e) => e.stopPropagation()}>
        <h3>{options.title}</h3>
        {options.body && <p className="muted">{options.body}</p>}
        <div className="choice-list">
          {[...options.choices, ...late].map((choice) => (
            <button
              key={choice.id}
              type="button"
              className={`choice-btn ${choice.primary ? 'primary' : ''} ${
                choice.danger ? 'danger' : ''
              } ${late.includes(choice) ? 'late' : ''}`}
              onClick={() => close(choice.id)}
            >
              <span className="choice-label">{choice.label}</span>
              {choice.hint && <span className="choice-hint">{choice.hint}</span>}
            </button>
          ))}
        </div>
        <div className="confirm-actions">
          <button className="btn btn-ghost" onClick={() => close(null)}>
            {options.cancelLabel ?? t('common.cancel')}
          </button>
        </div>
      </div>
    </div>
  );
}

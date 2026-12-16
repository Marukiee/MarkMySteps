import { useRef, useState } from "react";
import { CODE_LENGTH, nextCode } from "../lib/oneTimeCode";
import { t } from "../i18n";
import "./codeboxes.css";

/**
 * A code from an authenticator app as six boxes, one digit each, so you see it
 * is six digits (Mark). Underneath it is one field laid over the boxes: typing
 * moves on a box, deleting goes a box back and clears it, and a pasted or
 * filled code spreads over all six at once. One field, so a password manager
 * and the phone's code autofill fill it as they fill any code field.
 */
export function CodeBoxes({
  id,
  value,
  onChange,
  onComplete,
  autoFocus,
  disabled,
}: {
  id: string;
  value: string;
  onChange: (code: string) => void;
  /** Gets the code the moment the sixth digit is in. */
  onComplete?: (code: string) => void;
  autoFocus?: boolean;
  disabled?: boolean;
}) {
  const field = useRef<HTMLInputElement>(null);
  const [focused, setFocused] = useState(false);
  // The caret always after the last digit: a click on any box means "go on
  // here", as in the code fields people know.
  const keepAtEnd = () => {
    const el = field.current;
    if (!el) return;
    const end = el.value.length;
    if (el.selectionStart !== end || el.selectionEnd !== end)
      el.setSelectionRange(end, end);
  };
  const active = Math.min(value.length, CODE_LENGTH - 1);
  return (
    <div className="code-boxes" data-focused={focused}>
      <input
        id={id}
        ref={field}
        className="code-boxes-input"
        type="text"
        inputMode="numeric"
        pattern="[0-9]*"
        autoComplete="one-time-code"
        autoFocus={autoFocus}
        disabled={disabled}
        required
        spellCheck={false}
        value={value}
        onChange={(e) => {
          const next = nextCode(value, e.target.value);
          if (next === value) return;
          onChange(next);
          if (next.length === CODE_LENGTH && value.length < CODE_LENGTH)
            onComplete?.(next);
        }}
        onFocus={() => {
          setFocused(true);
          requestAnimationFrame(keepAtEnd);
        }}
        onBlur={() => setFocused(false)}
        onSelect={keepAtEnd}
      />
      {Array.from({ length: CODE_LENGTH }, (_, i) => (
        <span
          key={i}
          className="code-box"
          data-active={focused && i === active}
          data-filled={i < value.length}
          aria-hidden="true"
        >
          {value[i] ?? ""}
        </span>
      ))}
    </div>
  );
}

/**
 * Where a code from the app or a recovery code will do: the six boxes, and
 * under them the switch to a recovery code in a plain field, as on the
 * sign-in screen. Switching empties what was typed.
 */
export function CodeOrRecovery({
  id,
  label,
  value,
  onChange,
  recovery,
  onRecovery,
  autoFocus,
}: {
  id: string;
  label: string;
  value: string;
  onChange: (code: string) => void;
  recovery: boolean;
  onRecovery: (recovery: boolean) => void;
  autoFocus?: boolean;
}) {
  return (
    <div className="field code-or-recovery">
      <label htmlFor={id}>
        {recovery ? t("auth.mfa.recoveryLabel") : label}
      </label>
      {recovery ? (
        <input
          id={id}
          required
          autoFocus
          autoComplete="one-time-code"
          autoCapitalize="characters"
          spellCheck={false}
          maxLength={24}
          placeholder="XXXX-XXXX-XXXX-XXXX"
          value={value}
          onChange={(e) => onChange(e.target.value)}
        />
      ) : (
        <CodeBoxes
          id={id}
          value={value}
          onChange={onChange}
          autoFocus={autoFocus}
        />
      )}
      <button
        type="button"
        className="btn btn-tonal btn-compact"
        onClick={() => {
          onChange("");
          onRecovery(!recovery);
        }}
      >
        {recovery ? t("auth.mfa.useApp") : t("auth.mfa.useRecovery")}
      </button>
    </div>
  );
}

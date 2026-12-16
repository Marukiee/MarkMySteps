import { useId, useState, type InputHTMLAttributes, type ReactNode } from 'react';
import { t } from '../i18n';
import { characters, fitName } from '../lib/nameLimits';
import './nameinput.css';

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'maxLength'> & {
  value: string;
  /** One of NAME_LIMITS. */
  limit: number;
  onValue: (value: string) => void;
  /** Draws what stands around the line itself (an "@", an icon), so the note comes under all of it. */
  frame?: (line: ReactNode) => ReactNode;
};

/**
 * The field for every name someone types: it stops at the limit, cuts a paste without splitting an emoji, and
 * leaves a longer name from before alone (you can only take from it). No counter: "18/20" reads as a number you
 * should reach (Mark). Only once something did not fit, "Maximaal 20 tekens" comes under it, until the name is
 * shorter again or you leave the field.
 */
export default function NameInput({ value, limit, onValue, frame, ...input }: Props) {
  const id = useId();
  const [over, setOver] = useState(false);
  const full = (text: string) => characters(text).length >= limit;
  const tell = over && full(value);
  const note = t('common.nameTooLong', { max: limit });
  const line = (
    <input
      {...input}
      value={value}
      aria-describedby={[input['aria-describedby'], tell && id].filter(Boolean).join(' ') || undefined}
      onChange={(e) => {
        const el = e.target;
        const { text, caret } = fitName(value, el.value, limit);
        if (caret !== null) {
          // Put right here already: left to React, the cursor would jump to the end.
          el.value = text;
          el.setSelectionRange(caret, caret);
        }
        setOver(caret !== null || (tell && full(text)));
        if (text !== value) onValue(text);
      }}
      onBlur={(e) => {
        setOver(false);
        input.onBlur?.(e);
      }}
    />
  );
  return (
    <div className="name-input">
      {frame ? frame(line) : line}
      <div className="name-note" data-open={tell} aria-hidden="true">
        <span id={id}>{note}</span>
      </div>
      <span className="name-said" role="status">
        {tell ? note : ''}
      </span>
    </div>
  );
}

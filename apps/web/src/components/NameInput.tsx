import { useId, useRef, type InputHTMLAttributes } from 'react';
import { fitName, nameCounter } from '../lib/nameLimits';
import './nameinput.css';

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'maxLength'> & {
  value: string;
  /** One of NAME_LIMITS. */
  limit: number;
  onValue: (value: string) => void;
};

/**
 * The field for every name someone types: it stops at the limit, cuts a paste without splitting an emoji, and
 * leaves a longer name from before alone (you can only take from it). "34/40" stands at the end of the field while
 * you type the last ten characters; it lies over the field, so nothing moves when it comes.
 */
export default function NameInput({ value, limit, onValue, ...input }: Props) {
  const id = useId();
  const count = nameCounter(value, limit);
  // The last count stays there while it fades out.
  const last = useRef('');
  if (count) last.current = count;
  return (
    <div className="name-input" data-near={count !== null}>
      <input
        {...input}
        value={value}
        aria-describedby={[input['aria-describedby'], count && id].filter(Boolean).join(' ') || undefined}
        onChange={(e) => {
          const el = e.target;
          const { text, caret } = fitName(value, el.value, limit);
          if (caret !== null) {
            // Put right here already: left to React, the cursor would jump to the end.
            el.value = text;
            el.setSelectionRange(caret, caret);
          }
          if (text !== value) onValue(text);
        }}
      />
      <span id={id} className="name-count" aria-hidden={count === null}>
        {last.current}
      </span>
    </div>
  );
}

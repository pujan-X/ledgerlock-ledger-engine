import { forwardRef, useId, type InputHTMLAttributes, type ReactNode } from 'react';

interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  label: string;
  error?: string;
  hint?: string;
  rightAdornment?: ReactNode;
}

export const Input = forwardRef<HTMLInputElement, InputProps>(function Input(
  { label, error, hint, rightAdornment, id, className = '', ...props },
  ref,
) {
  const generatedId = useId();
  const inputId = id ?? generatedId;
  const errorId = `${inputId}-error`;
  const hintId = `${inputId}-hint`;

  return (
    <div className="space-y-1.5">
      <label
        htmlFor={inputId}
        className="block text-sm font-medium text-paper-ink dark:text-charcoal-ink"
      >
        {label}
      </label>
      <div className="relative">
        <input
          ref={ref}
          id={inputId}
          aria-invalid={error ? 'true' : undefined}
          aria-describedby={error ? errorId : hint ? hintId : undefined}
          className={`min-h-[44px] w-full rounded-md border bg-white px-3 py-2 text-sm text-paper-ink placeholder:text-stone-500 transition-colors duration-150 dark:bg-charcoal dark:text-charcoal-ink dark:placeholder:text-zinc-400 ${
            error
              ? 'border-red-600 focus:border-red-600'
              : 'border-paper-border focus:border-ledger dark:border-charcoal-border dark:focus:border-ledger-darkAccent'
          } ${rightAdornment ? 'pr-11' : ''} ${className}`}
          {...props}
        />
        {rightAdornment && (
          <div className="absolute inset-y-0 right-0 flex items-center pr-1.5">
            {rightAdornment}
          </div>
        )}
      </div>
      {hint && !error && (
        <p id={hintId} className="text-xs text-paper-muted dark:text-charcoal-muted">
          {hint}
        </p>
      )}
      {error && (
        <p id={errorId} role="alert" className="text-xs font-medium text-red-700 dark:text-red-400">
          {error}
        </p>
      )}
    </div>
  );
});

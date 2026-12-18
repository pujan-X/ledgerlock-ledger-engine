import { forwardRef, useId, type SelectHTMLAttributes } from 'react';

interface SelectProps extends SelectHTMLAttributes<HTMLSelectElement> {
  label: string;
  error?: string;
  hint?: string;
}

export const Select = forwardRef<HTMLSelectElement, SelectProps>(function Select(
  { label, error, hint, id, className = '', children, ...props },
  ref,
) {
  const generatedId = useId();
  const selectId = id ?? generatedId;
  const errorId = `${selectId}-error`;
  const hintId = `${selectId}-hint`;

  return (
    <div className="space-y-1.5">
      <label
        htmlFor={selectId}
        className="block text-xs font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted"
      >
        {label}
      </label>
      <select
        ref={ref}
        id={selectId}
        aria-invalid={error ? 'true' : undefined}
        aria-describedby={error ? errorId : hint ? hintId : undefined}
        className={`min-h-[44px] w-full rounded-lg border bg-paper-card px-3 py-2 text-base text-ink transition-colors duration-150 dark:bg-night dark:text-night-ink ${
          error
            ? 'border-danger focus:border-danger'
            : 'border-paper-border focus:border-brass dark:border-night-border dark:focus:border-brass-dark'
        } ${className}`}
        {...props}
      >
        {children}
      </select>
      {hint && !error && (
        <p id={hintId} className="text-xs text-ink-muted dark:text-night-muted">
          {hint}
        </p>
      )}
      {error && (
        <p id={errorId} role="alert" className="text-xs font-medium text-danger dark:text-red-400">
          {error}
        </p>
      )}
    </div>
  );
});

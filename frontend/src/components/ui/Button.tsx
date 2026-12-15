import { forwardRef, type ButtonHTMLAttributes, type ReactNode } from 'react';
import { Loader2 } from 'lucide-react';

export type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger';
export type ButtonSize = 'sm' | 'md' | 'lg';

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  size?: ButtonSize;
  loading?: boolean;
  leftIcon?: ReactNode;
}

const VARIANT_CLASSES: Record<ButtonVariant, string> = {
  primary:
    'bg-ledger text-white font-medium hover:bg-ledger-hover active:bg-ledger-active disabled:opacity-50 dark:bg-ledger-darkAccent dark:text-white dark:hover:bg-ledger',
  secondary:
    'bg-white text-paper-ink border border-paper-border font-medium hover:bg-paper-subtle active:bg-stone-200 dark:bg-charcoal-surface dark:text-charcoal-ink dark:border-charcoal-border dark:hover:bg-charcoal-elevated',
  ghost:
    'text-paper-muted hover:bg-paper-subtle hover:text-paper-ink dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink',
  danger:
    'bg-red-700 text-white font-medium hover:bg-red-800 active:bg-red-900 disabled:opacity-50',
};

const SIZE_CLASSES: Record<ButtonSize, string> = {
  sm: 'min-h-[44px] px-3.5 py-2 text-sm',
  md: 'min-h-[44px] px-4 py-2 text-sm',
  lg: 'min-h-[46px] px-5 py-2.5 text-sm',
};

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(function Button(
  {
    variant = 'primary',
    size = 'md',
    loading = false,
    disabled,
    leftIcon,
    className = '',
    children,
    type = 'button',
    ...props
  },
  ref,
) {
  return (
    <button
      ref={ref}
      type={type}
      disabled={disabled || loading}
      className={`inline-flex items-center justify-center gap-2 rounded-md transition-colors duration-150 disabled:cursor-not-allowed ${VARIANT_CLASSES[variant]} ${SIZE_CLASSES[size]} ${className}`}
      {...props}
    >
      {loading ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : leftIcon}
      <span>{children}</span>
    </button>
  );
});

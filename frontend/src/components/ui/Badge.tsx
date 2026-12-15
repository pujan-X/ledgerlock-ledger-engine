import type { ReactNode } from 'react';

export type BadgeTone = 'neutral' | 'balanced' | 'amber' | 'rose';

const TONE_CLASSES: Record<BadgeTone, string> = {
  neutral:
    'border-paper-border bg-paper-subtle text-paper-ink dark:border-charcoal-border dark:bg-charcoal-elevated dark:text-charcoal-ink',
  balanced:
    'border-green-800/25 bg-ledger-soft text-ledger dark:border-emerald-800/60 dark:bg-emerald-950/50 dark:text-emerald-300',
  amber:
    'border-amber-700/25 bg-amber-50 text-amber-900 dark:border-amber-800/60 dark:bg-amber-950/40 dark:text-amber-200',
  rose: 'border-red-700/25 bg-red-50 text-red-900 dark:border-red-800/60 dark:bg-red-950/40 dark:text-red-200',
};

export function Badge({
  children,
  tone = 'neutral',
  className = '',
}: {
  children: ReactNode;
  tone?: BadgeTone;
  className?: string;
}) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-md border px-2 py-0.5 text-xs font-medium ${TONE_CLASSES[tone]} ${className}`}
    >
      {children}
    </span>
  );
}

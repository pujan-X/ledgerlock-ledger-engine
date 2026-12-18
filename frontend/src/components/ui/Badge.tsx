import type { ReactNode } from 'react';

export type BadgeTone = 'neutral' | 'balanced' | 'brass' | 'rose';

const TONE_CLASSES: Record<BadgeTone, string> = {
  neutral:
    'border-paper-border bg-paper-subtle text-ink dark:border-night-border dark:bg-night-elevated dark:text-night-ink',
  balanced:
    'border-green-800/25 bg-balanced-soft text-balanced dark:border-emerald-800/60 dark:bg-emerald-950/50 dark:text-emerald-300',
  brass:
    'border-brass/30 bg-brass-soft text-brass-ink dark:border-brass-dark/40 dark:bg-amber-950/40 dark:text-amber-300',
  rose: 'border-danger/25 bg-danger-soft text-danger dark:border-red-900 dark:bg-red-950/40 dark:text-red-300',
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

import type { ReactNode } from 'react';

export type BadgeTone = 'neutral' | 'emerald' | 'amber' | 'rose' | 'teal';

const TONE_CLASSES: Record<BadgeTone, string> = {
  neutral:
    'border-slate-200 bg-slate-100 text-slate-700 dark:border-slate-700 dark:bg-slate-800/80 dark:text-slate-300',
  emerald: 'border-emerald-500/30 bg-emerald-500/15 text-emerald-800 dark:text-emerald-300',
  teal: 'border-teal-500/30 bg-teal-500/15 text-teal-800 dark:text-teal-300',
  amber: 'border-amber-500/30 bg-amber-500/15 text-amber-800 dark:text-amber-300',
  rose: 'border-rose-500/30 bg-rose-500/15 text-rose-800 dark:text-rose-300',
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
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-semibold ${TONE_CLASSES[tone]} ${className}`}
    >
      {children}
    </span>
  );
}

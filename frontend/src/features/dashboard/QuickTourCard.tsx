import { Check, Circle, X } from 'lucide-react';
import { Link } from 'react-router-dom';
import { Card } from '../../components/ui/Card';
import type { QuickTourState } from './quickTourStorage';

interface QuickTourCardProps {
  state: QuickTourState;
  onDismiss: () => void;
}

export function QuickTourCard({ state, onDismiss }: QuickTourCardProps) {
  if (state.dismissed) {
    return null;
  }

  const steps = [
    {
      id: 'deposit',
      done: state.deposited,
      label: '1. Add test money to a wallet',
      to: '/app/deposit',
    },
    {
      id: 'transfer',
      done: state.transferred,
      label: '2. Send money (confirm T-account)',
      to: '/app/transfer',
    },
    {
      id: 'statement',
      done: state.viewedStatement,
      label: '3. View your ledger statement',
      to: '/app/statements',
    },
    {
      id: 'retry',
      done: state.retriedDemo,
      label: '4. Try "Retry demo" on a receipt',
      to: '/app/transfer',
    },
  ];

  const completedCount = steps.filter((s) => s.done).length;

  return (
    <Card aria-label="Quick tour checklist">
      <div className="flex items-start justify-between gap-3">
        <div>
          <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-brass-ink dark:text-brass-dark">
            Quick tour · {completedCount}/{steps.length} complete
          </p>
          <h2 className="mt-1 font-serif text-base font-semibold text-ink dark:text-night-ink">
            Four things to try with fake money
          </h2>
        </div>
        <button
          type="button"
          onClick={onDismiss}
          aria-label="Dismiss quick tour"
          className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-lg text-ink-muted transition-colors duration-150 hover:bg-paper-subtle hover:text-ink dark:text-night-muted dark:hover:bg-night-elevated dark:hover:text-night-ink"
        >
          <X className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
        </button>
      </div>

      <ul className="mt-4 grid gap-2 sm:grid-cols-2">
        {steps.map((step) => (
          <li key={step.id}>
            <Link
              to={step.to}
              className={`flex min-h-[44px] items-center gap-2.5 rounded-lg border px-3 py-2 text-xs transition-colors duration-150 ${
                step.done
                  ? 'border-green-800/25 bg-balanced-soft text-balanced dark:border-emerald-800/60 dark:bg-emerald-950/30 dark:text-emerald-300'
                  : 'border-paper-border bg-paper text-ink hover:bg-paper-subtle dark:border-night-border dark:bg-night dark:text-night-ink dark:hover:bg-night-elevated'
              }`}
            >
              {step.done ? (
                <Check className="h-3.5 w-3.5 shrink-0" strokeWidth={1.5} aria-hidden="true" />
              ) : (
                <Circle
                  className="h-3.5 w-3.5 shrink-0 opacity-60"
                  strokeWidth={1.5}
                  aria-hidden="true"
                />
              )}
              <span className={step.done ? 'font-medium' : ''}>{step.label}</span>
            </Link>
          </li>
        ))}
      </ul>
    </Card>
  );
}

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
      label: '2. Send money (confirm double-entry transfer)',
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
      label: '4. Try the "Retry demo" button on a transfer receipt',
      to: '/app/transfer',
    },
  ];

  const completedCount = steps.filter((s) => s.done).length;

  return (
    <Card aria-label="Quick tour checklist">
      <div className="flex items-start justify-between gap-3">
        <div>
          <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
            Quick tour · {completedCount}/{steps.length} complete
          </p>
          <h2 className="mt-1 text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
            Four things to try with fake money
          </h2>
        </div>
        <button
          type="button"
          onClick={onDismiss}
          aria-label="Dismiss quick tour"
          className="inline-flex min-h-[36px] min-w-[36px] items-center justify-center rounded-md text-paper-muted transition-colors hover:bg-paper-subtle hover:text-paper-ink dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink"
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </button>
      </div>

      <ul className="mt-4 grid gap-2 sm:grid-cols-2">
        {steps.map((step) => (
          <li key={step.id}>
            <Link
              to={step.to}
              className={`flex min-h-[44px] items-center gap-2.5 rounded-md border px-3 py-2 text-xs transition-colors ${
                step.done
                  ? 'border-green-800/25 bg-ledger-soft text-ledger dark:border-emerald-800/60 dark:bg-emerald-950/30 dark:text-emerald-300'
                  : 'border-paper-border bg-paper text-paper-ink hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-ink dark:hover:bg-charcoal-elevated'
              }`}
            >
              {step.done ? (
                <Check className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              ) : (
                <Circle className="h-3.5 w-3.5 shrink-0 opacity-60" aria-hidden="true" />
              )}
              <span className={step.done ? 'font-medium' : ''}>{step.label}</span>
            </Link>
          </li>
        ))}
      </ul>
    </Card>
  );
}

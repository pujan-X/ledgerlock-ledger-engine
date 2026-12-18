import { BookOpen, Code2, ExternalLink, FileCode2 } from 'lucide-react';
import { Link } from 'react-router-dom';
import { Tooltip } from '../../components/ui/Tooltip';
import { env } from '../../config/env';
import { DoubleEntryVisual } from './DoubleEntryVisual';

const HOW_IT_WORKS = [
  {
    step: '01',
    title: 'Create a test wallet',
    description: 'Sign up with a throwaway email and open a USD, EUR, INR, or GBP wallet.',
  },
  {
    step: '02',
    title: 'Deposit and transfer',
    description:
      'Add test funds and send between wallets. Every movement records two matching lines.',
  },
  {
    step: '03',
    title: 'Verify the books',
    description: 'Retry any transfer with the same safety key and inspect the T-account receipt.',
  },
];

export function LandingPage() {
  return (
    <div className="mx-auto max-w-6xl px-4 pb-16 pt-10 sm:px-6 sm:pt-14">
      {/* Hero */}
      <section className="grid items-start gap-10 lg:grid-cols-12">
        <div className="min-w-0 space-y-6 lg:col-span-5 lg:pt-4">
          <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-brass-ink dark:text-brass-dark">
            The ledger book, modernised
          </p>

          <h1 className="font-serif text-3xl font-semibold tracking-tight text-ink sm:text-4xl dark:text-night-ink">
            Every rupee is recorded twice, so the books always balance.
          </h1>

          <p className="text-sm leading-relaxed text-ink-muted sm:text-base dark:text-night-muted">
            Create test wallets with fake money, transfer funds safely across retries, and inspect
            the exact double-entry records behind every balance.
          </p>

          <div className="flex flex-wrap items-center gap-3 pt-1">
            <Link
              to="/register"
              className="inline-flex min-h-[44px] items-center justify-center rounded-lg bg-ink px-5 py-2.5 text-sm font-medium text-white transition-colors duration-150 hover:bg-ink-hover dark:bg-night-ink dark:text-ink dark:hover:bg-white"
            >
              Try the demo
            </Link>
            <Link
              to="/login"
              className="inline-flex min-h-[44px] items-center justify-center rounded-lg border border-paper-border bg-paper-card px-5 py-2.5 text-sm font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
            >
              Sign in
            </Link>
          </div>

          <p className="font-mono text-xs text-ink-muted dark:text-night-muted">
            USD · EUR · INR · GBP · No real money or bank credentials
          </p>
        </div>

        <div className="min-w-0 lg:col-span-7">
          <DoubleEntryVisual />
        </div>
      </section>

      {/* How it works */}
      <section
        className="mt-16 border-t border-paper-border pt-10 dark:border-night-border"
        aria-labelledby="how-it-works-heading"
      >
        <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
          Three steps
        </p>
        <h2
          id="how-it-works-heading"
          className="mt-1 font-serif text-2xl font-semibold tracking-tight text-ink dark:text-night-ink"
        >
          How it works
        </h2>

        <div className="mt-6 grid gap-5 md:grid-cols-3">
          {HOW_IT_WORKS.map((item) => (
            <div
              key={item.step}
              className="rounded-lg border border-paper-border bg-paper-card p-5 shadow-ledger dark:border-night-border dark:bg-night-surface"
            >
              <span className="font-mono text-xs font-semibold text-brass-ink tabular-figures dark:text-brass-dark">
                STEP {item.step}
              </span>
              <h3 className="mt-2 text-sm font-semibold text-ink dark:text-night-ink">
                {item.title}
              </h3>
              <p className="mt-1.5 text-sm leading-relaxed text-ink-muted dark:text-night-muted">
                {item.description}
              </p>
            </div>
          ))}
        </div>
      </section>

      {/* Built for correctness strip */}
      <section
        className="mt-14 border-t border-paper-border pt-10 dark:border-night-border"
        aria-labelledby="correctness-heading"
      >
        <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-end">
          <div>
            <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
              Engineering invariants
            </p>
            <h2
              id="correctness-heading"
              className="mt-1 font-serif text-2xl font-semibold tracking-tight text-ink dark:text-night-ink"
            >
              Built for correctness
            </h2>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <a
              href={env.githubUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-1.5 rounded-lg border border-paper-border bg-paper-card px-3.5 py-2 text-xs font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
            >
              <Code2
                className="h-3.5 w-3.5 text-brass-ink dark:text-brass-dark"
                strokeWidth={1.5}
                aria-hidden="true"
              />
              <span>GitHub</span>
              <ExternalLink className="h-3 w-3 opacity-60" strokeWidth={1.5} aria-hidden="true" />
            </a>
            <a
              href={env.swaggerUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-1.5 rounded-lg border border-paper-border bg-paper-card px-3.5 py-2 text-xs font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
            >
              <FileCode2
                className="h-3.5 w-3.5 text-brass-ink dark:text-brass-dark"
                strokeWidth={1.5}
                aria-hidden="true"
              />
              <span>Swagger UI</span>
              <ExternalLink className="h-3 w-3 opacity-60" strokeWidth={1.5} aria-hidden="true" />
            </a>
            <a
              href={env.readmeUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-1.5 rounded-lg border border-paper-border bg-paper-card px-3.5 py-2 text-xs font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
            >
              <BookOpen
                className="h-3.5 w-3.5 text-brass-ink dark:text-brass-dark"
                strokeWidth={1.5}
                aria-hidden="true"
              />
              <span>README</span>
              <ExternalLink className="h-3 w-3 opacity-60" strokeWidth={1.5} aria-hidden="true" />
            </a>
          </div>
        </div>

        <div className="mt-6 grid gap-5 md:grid-cols-3" aria-label="Core accounting guarantees">
          <div className="rounded-lg border border-paper-border bg-paper-card p-5 shadow-ledger dark:border-night-border dark:bg-night-surface">
            <h3 className="flex items-center gap-1 text-sm font-semibold text-ink dark:text-night-ink">
              <span>Never lose a cent</span>
              <Tooltip
                label="Ordered locking"
                explanation="Accounts are sorted by canonical UUID and locked via ORDER BY id ASC FOR UPDATE inside one atomic transaction before writing opposing entries."
              />
            </h3>
            <p className="mt-1.5 text-xs leading-relaxed text-ink-muted dark:text-night-muted">
              Ordered row locks write balanced debit and credit entries without deadlocks or
              negative balances.
            </p>
          </div>

          <div className="rounded-lg border border-paper-border bg-paper-card p-5 shadow-ledger dark:border-night-border dark:bg-night-surface">
            <h3 className="flex items-center gap-1 text-sm font-semibold text-ink dark:text-night-ink">
              <span>Safe to retry</span>
              <Tooltip
                label="Idempotency"
                explanation="Every money movement carries an Idempotency-Key. Duplicate clicks or network retries replay the original receipt rather than moving funds again."
              />
            </h3>
            <p className="mt-1.5 text-xs leading-relaxed text-ink-muted dark:text-night-muted">
              Redis + PostgreSQL uniqueness guarantees duplicate requests never charge twice.
            </p>
          </div>

          <div className="rounded-lg border border-paper-border bg-paper-card p-5 shadow-ledger dark:border-night-border dark:bg-night-surface">
            <h3 className="flex items-center gap-1 text-sm font-semibold text-ink dark:text-night-ink">
              <span>Always provable</span>
              <Tooltip
                label="Reconciliation"
                explanation="A read-only REPEATABLE READ audit compares cached balances against SUM(CREDIT) - SUM(DEBIT) without blocking transfers."
              />
            </h3>
            <p className="mt-1.5 text-xs leading-relaxed text-ink-muted dark:text-night-muted">
              Read-only reconciliation verifies every wallet and proves each currency sums to zero.
            </p>
          </div>
        </div>
      </section>
    </div>
  );
}

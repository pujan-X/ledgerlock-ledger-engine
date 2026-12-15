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
    description:
      'Re-send requests with the same safety key or inspect raw statement entries anytime.',
  },
];

export function LandingPage() {
  return (
    <div className="mx-auto max-w-5xl px-4 pb-16 pt-10 sm:px-6 sm:pt-12">
      {/* Hero */}
      <section className="grid items-start gap-8 lg:grid-cols-12">
        <div className="space-y-5 lg:col-span-6">
          <p className="font-mono text-xs font-medium uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
            Double-entry ledger sandbox
          </p>

          <h1 className="text-2xl font-semibold tracking-tight text-paper-ink sm:text-3xl dark:text-charcoal-ink">
            Every rupee is recorded twice, so the books always balance.
          </h1>

          <p className="text-sm leading-relaxed text-paper-muted sm:text-base dark:text-charcoal-muted">
            Create test wallets with fake money, transfer funds safely even across retries, and read
            the exact ledger entries behind every balance.
          </p>

          <div className="flex flex-wrap items-center gap-3 pt-1">
            <Link
              to="/register"
              className="inline-flex min-h-[44px] items-center justify-center rounded-md bg-ledger px-5 py-2.5 text-sm font-medium text-white transition-colors hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
            >
              Try the demo
            </Link>
            <Link
              to="/login"
              className="inline-flex min-h-[44px] items-center justify-center rounded-md border border-paper-border bg-white px-5 py-2.5 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
            >
              Sign in
            </Link>
          </div>
        </div>

        <div className="lg:col-span-6">
          <DoubleEntryVisual />
        </div>
      </section>

      {/* How it works + Guarantees */}
      <section
        className="mt-12 border-t border-paper-border pt-10 dark:border-charcoal-border"
        aria-labelledby="how-it-works-heading"
      >
        <h2
          id="how-it-works-heading"
          className="text-lg font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink"
        >
          How it works
        </h2>

        <div className="mt-5 grid gap-4 md:grid-cols-3">
          {HOW_IT_WORKS.map((item) => (
            <div
              key={item.step}
              className="rounded-lg border border-paper-border bg-white p-4 dark:border-charcoal-border dark:bg-charcoal-surface"
            >
              <span className="font-mono text-xs font-medium text-ledger tabular-figures dark:text-ledger-darkAccent">
                STEP {item.step}
              </span>
              <h3 className="mt-1.5 text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
                {item.title}
              </h3>
              <p className="mt-1 text-sm leading-relaxed text-paper-muted dark:text-charcoal-muted">
                {item.description}
              </p>
            </div>
          ))}
        </div>

        <div className="mt-6 grid gap-4 md:grid-cols-3" aria-label="Core accounting guarantees">
          <div className="rounded-lg border border-paper-border bg-white p-4 dark:border-charcoal-border dark:bg-charcoal-surface">
            <h3 className="flex items-center gap-1.5 text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
              <span>Never lose a cent</span>
              <Tooltip
                label="Ledger"
                explanation="An append-only history book of every money movement. Past records can never be edited or erased; mistakes are corrected with a reversal entry."
              />
            </h3>
            <p className="mt-1 text-xs leading-relaxed text-paper-muted dark:text-charcoal-muted">
              Ordered row locks write balanced debit and credit entries atomically. Non-overdraft
              wallets cannot drop below zero.
            </p>
          </div>

          <div className="rounded-lg border border-paper-border bg-white p-4 dark:border-charcoal-border dark:bg-charcoal-surface">
            <h3 className="flex items-center gap-1.5 text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
              <span>Safe to retry</span>
              <Tooltip
                label="Idempotency"
                explanation="Each operation carries an Idempotency-Key header. Retrying after a timeout returns the original receipt without charging again."
              />
            </h3>
            <p className="mt-1 text-xs leading-relaxed text-paper-muted dark:text-charcoal-muted">
              Duplicate clicks reuse the same request key, so the server replays the original
              transaction rather than moving money twice.
            </p>
          </div>

          <div className="rounded-lg border border-paper-border bg-white p-4 dark:border-charcoal-border dark:bg-charcoal-surface">
            <h3 className="flex items-center gap-1.5 text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
              <span>Always provable</span>
              <Tooltip
                label="Reconciliation"
                explanation="A read-only audit scan that recomputes every wallet balance from raw entries and checks that per-currency totals net to zero."
              />
            </h3>
            <p className="mt-1 text-xs leading-relaxed text-paper-muted dark:text-charcoal-muted">
              Read-only reconciliation scans compare every wallet against raw entries without
              blocking transfers.
            </p>
          </div>
        </div>
      </section>

      {/* For developers */}
      <section
        className="mt-12 border-t border-paper-border pt-8 dark:border-charcoal-border"
        aria-labelledby="developers-heading"
      >
        <div className="flex flex-col justify-between gap-4 rounded-lg border border-paper-border bg-white p-5 sm:flex-row sm:items-center dark:border-charcoal-border dark:bg-charcoal-surface">
          <div>
            <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
              For developers
            </p>
            <h2
              id="developers-heading"
              className="mt-1 text-base font-semibold text-paper-ink dark:text-charcoal-ink"
            >
              Spring Boot, PostgreSQL 16, Flyway, and Redis
            </h2>
            <p className="mt-0.5 text-xs text-paper-muted dark:text-charcoal-muted">
              Pessimistic lock ordering, append-only triggers, OpenAPI 3 specification, and JMeter
              load reports.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <a
              href={env.githubUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-1.5 rounded-md border border-paper-border bg-paper px-3.5 py-2 text-xs font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
            >
              <Code2
                className="h-3.5 w-3.5 text-ledger dark:text-ledger-darkAccent"
                aria-hidden="true"
              />
              <span>GitHub</span>
              <ExternalLink className="h-3 w-3 opacity-60" aria-hidden="true" />
            </a>
            <a
              href={env.swaggerUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-1.5 rounded-md border border-paper-border bg-paper px-3.5 py-2 text-xs font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
            >
              <FileCode2
                className="h-3.5 w-3.5 text-ledger dark:text-ledger-darkAccent"
                aria-hidden="true"
              />
              <span>Swagger UI</span>
              <ExternalLink className="h-3 w-3 opacity-60" aria-hidden="true" />
            </a>
            <a
              href={env.readmeUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-1.5 rounded-md border border-paper-border bg-paper px-3.5 py-2 text-xs font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
            >
              <BookOpen
                className="h-3.5 w-3.5 text-ledger dark:text-ledger-darkAccent"
                aria-hidden="true"
              />
              <span>README</span>
              <ExternalLink className="h-3 w-3 opacity-60" aria-hidden="true" />
            </a>
          </div>
        </div>
      </section>
    </div>
  );
}

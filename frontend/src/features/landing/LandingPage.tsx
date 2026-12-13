import { motion, useReducedMotion } from 'framer-motion';
import {
  ArrowRight,
  BookOpen,
  CheckCheck,
  Code2,
  ExternalLink,
  RefreshCw,
  ShieldCheck,
  Sparkles,
} from 'lucide-react';
import { Link } from 'react-router-dom';
import { Badge } from '../../components/ui/Badge';
import { Card } from '../../components/ui/Card';
import { Tooltip } from '../../components/ui/Tooltip';
import { env } from '../../config/env';
import { DoubleEntryVisual } from './DoubleEntryVisual';

const HOW_IT_WORKS = [
  {
    step: '01',
    title: 'Open a demo wallet',
    description:
      'Sign up with a throwaway email and create a USD, EUR, INR, or GBP test wallet in seconds.',
  },
  {
    step: '02',
    title: 'Add fake money & send',
    description:
      'Deposit test funds and transfer to another wallet. Every move records matching money-out and money-in lines.',
  },
  {
    step: '03',
    title: 'Prove every number',
    description:
      'Tap "Retry demo" to prove duplicate clicks never charge twice, and inspect the balanced ledger proof.',
  },
];

export function LandingPage() {
  const reducedMotion = useReducedMotion();

  return (
    <div className="mx-auto max-w-6xl px-4 pb-20 pt-10 sm:px-6 sm:pt-14">
      {/* Hero */}
      <section className="grid items-center gap-10 lg:grid-cols-12">
        <motion.div
          initial={reducedMotion ? undefined : { opacity: 0, y: 12 }}
          animate={reducedMotion ? undefined : { opacity: 1, y: 0 }}
          transition={{ duration: 0.4 }}
          className="space-y-6 lg:col-span-6"
        >
          <Badge tone="emerald">
            <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
            Interactive Financial Ledger Sandbox
          </Badge>

          <h1 className="text-4xl font-bold tracking-tight text-slate-950 dark:text-white sm:text-5xl">
            Every rupee is recorded twice, so the books always balance.
          </h1>

          <p className="max-w-xl text-base leading-relaxed text-slate-600 dark:text-slate-300 sm:text-lg">
            Try it with fake money: create wallets, add test funds, send payments safely even if you
            click twice, and see the exact proof that nothing was lost.
          </p>

          <div className="flex flex-wrap items-center gap-3 pt-1">
            <Link
              to="/register"
              className="inline-flex min-h-[48px] items-center justify-center gap-2 rounded-xl bg-emerald-500 px-6 py-3 text-base font-semibold text-slate-950 shadow-sm shadow-emerald-500/25 transition-colors hover:bg-emerald-400"
            >
              <span>Try the demo</span>
              <ArrowRight className="h-4 w-4" aria-hidden="true" />
            </Link>
            <Link
              to="/login"
              className="inline-flex min-h-[48px] items-center justify-center rounded-xl border border-slate-300 bg-white/80 px-6 py-3 text-base font-semibold text-slate-900 transition-colors hover:bg-slate-100 dark:border-slate-700 dark:bg-surface-dark dark:text-slate-100 dark:hover:bg-elevated-dark"
            >
              Sign in
            </Link>
          </div>
        </motion.div>

        <div className="lg:col-span-6">
          <DoubleEntryVisual />
        </div>
      </section>

      {/* How it works */}
      <section className="mt-20" aria-labelledby="how-it-works-heading">
        <div className="mb-8">
          <h2
            id="how-it-works-heading"
            className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white sm:text-3xl"
          >
            How it works
          </h2>
          <p className="mt-2 text-sm text-slate-600 dark:text-slate-400">
            No finance jargon needed — see double-entry bookkeeping in three simple steps.
          </p>
        </div>

        <div className="grid gap-5 md:grid-cols-3">
          {HOW_IT_WORKS.map((item) => (
            <Card key={item.step} className="relative flex flex-col justify-between">
              <div>
                <span className="font-mono text-xs font-semibold text-emerald-600 dark:text-emerald-400">
                  STEP {item.step}
                </span>
                <h3 className="mt-2 text-lg font-semibold text-slate-900 dark:text-white">
                  {item.title}
                </h3>
                <p className="mt-2 text-sm leading-relaxed text-slate-600 dark:text-slate-300">
                  {item.description}
                </p>
              </div>
            </Card>
          ))}
        </div>
      </section>

      {/* Three benefit cards */}
      <section className="mt-16" aria-labelledby="guarantees-heading">
        <h2
          id="guarantees-heading"
          className="mb-8 text-2xl font-bold tracking-tight text-slate-900 dark:text-white sm:text-3xl"
        >
          Built like real money infrastructure
        </h2>

        <div className="grid gap-5 md:grid-cols-3">
          <Card glow>
            <div className="mb-4 flex h-11 w-11 items-center justify-center rounded-xl bg-emerald-500/15 text-emerald-600 dark:text-emerald-400">
              <CheckCheck className="h-5 w-5" aria-hidden="true" />
            </div>
            <h3 className="flex items-center gap-1.5 text-lg font-semibold text-slate-900 dark:text-white">
              <span>Never lose a cent</span>
              <Tooltip
                label="Ledger"
                explanation="An append-only history book of every money movement. Past records can never be edited or erased—mistakes are fixed with a clear reversal."
              />
            </h3>
            <p className="mt-2 text-sm leading-relaxed text-slate-600 dark:text-slate-300">
              Every movement writes two equal opposite lines inside one database lock. You cannot
              create money out of thin air or spend below zero.
            </p>
          </Card>

          <Card glow>
            <div className="mb-4 flex h-11 w-11 items-center justify-center rounded-xl bg-teal-500/15 text-teal-600 dark:text-teal-400">
              <RefreshCw className="h-5 w-5" aria-hidden="true" />
            </div>
            <h3 className="flex items-center gap-1.5 text-lg font-semibold text-slate-900 dark:text-white">
              <span>Safe to retry</span>
              <Tooltip
                label="Idempotency"
                explanation="Each action carries a unique safety key. Double-clicking or retrying after a flaky network returns the original result and never charges twice."
              />
            </h3>
            <p className="mt-2 text-sm leading-relaxed text-slate-600 dark:text-slate-300">
              Double-clicking or retrying after a dropped connection never charges you twice—the
              server recognizes the safety key and hands back the first receipt.
            </p>
          </Card>

          <Card glow>
            <div className="mb-4 flex h-11 w-11 items-center justify-center rounded-xl bg-emerald-500/15 text-emerald-600 dark:text-emerald-400">
              <ShieldCheck className="h-5 w-5" aria-hidden="true" />
            </div>
            <h3 className="flex items-center gap-1.5 text-lg font-semibold text-slate-900 dark:text-white">
              <span>Always provable</span>
              <Tooltip
                label="Reconciliation"
                explanation="An automated audit check that sums every raw ledger entry from scratch and proves each wallet balance matches and the global sum is zero."
              />
            </h3>
            <p className="mt-2 text-sm leading-relaxed text-slate-600 dark:text-slate-300">
              Admins can run a read-only integrity check at any time to verify every wallet balance
              against raw entries without blocking transfers.
            </p>
          </Card>
        </div>
      </section>

      {/* For developers strip */}
      <section className="mt-16" aria-labelledby="developers-heading">
        <Card className="flex flex-col justify-between gap-6 border-emerald-500/20 sm:flex-row sm:items-center">
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-emerald-600 dark:text-emerald-400">
              For developers
            </p>
            <h2
              id="developers-heading"
              className="mt-1 text-xl font-bold text-slate-900 dark:text-white"
            >
              Explore the Spring Boot + PostgreSQL engine under the hood
            </h2>
            <p className="mt-1 text-sm text-slate-600 dark:text-slate-300">
              Pessimistic lock ordering, Redis + DB idempotency, OpenAPI specs, and concurrency test
              proofs.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            <a
              href={env.githubUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-2 rounded-xl border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-800 transition-colors hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
            >
              <Code2 className="h-4 w-4 text-emerald-500" aria-hidden="true" />
              <span>GitHub</span>
              <ExternalLink className="h-3.5 w-3.5 opacity-60" aria-hidden="true" />
            </a>
            <a
              href={env.swaggerUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-2 rounded-xl border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-800 transition-colors hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
            >
              <Sparkles className="h-4 w-4 text-teal-500" aria-hidden="true" />
              <span>Swagger UI</span>
              <ExternalLink className="h-3.5 w-3.5 opacity-60" aria-hidden="true" />
            </a>
            <a
              href={env.readmeUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex min-h-[44px] items-center gap-2 rounded-xl border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-800 transition-colors hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:bg-slate-800"
            >
              <BookOpen className="h-4 w-4 text-emerald-500" aria-hidden="true" />
              <span>README</span>
              <ExternalLink className="h-3.5 w-3.5 opacity-60" aria-hidden="true" />
            </a>
          </div>
        </Card>
      </section>
    </div>
  );
}

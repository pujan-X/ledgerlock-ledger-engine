import { Check } from 'lucide-react';
import { Badge } from '../ui/Badge';

export interface TAccountLeg {
  accountLabel: string;
  sublabel?: string;
  amountFormatted: string;
  meta?: string;
}

interface TAccountMotifProps {
  title?: string;
  badgeText?: string;
  debits: TAccountLeg[];
  credits: TAccountLeg[];
  totalDebitFormatted: string;
  totalCreditFormatted: string;
  balanced?: boolean;
  balancedSealText?: string;
  size?: 'compact' | 'hero';
}

export function TAccountMotif({
  title = 'Double-entry T-account',
  badgeText,
  debits,
  credits,
  totalDebitFormatted,
  totalCreditFormatted,
  balanced = true,
  balancedSealText,
  size = 'compact',
}: TAccountMotifProps) {
  const isHero = size === 'hero';

  return (
    <div className="rounded-lg border border-paper-border bg-paper-card shadow-ledger dark:border-night-border dark:bg-night-surface">
      {/* Top header */}
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-paper-hairline px-4 py-3 sm:px-5 dark:border-night-border">
        <span className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
          {title}
        </span>
        {badgeText && <Badge tone="brass">{badgeText}</Badge>}
      </div>

      {/* Signature T-Account Structure: 2px Ink Navy crossbar + vertical split */}
      <div className="px-4 py-4 sm:px-6 sm:py-5">
        <div className="grid grid-cols-1 border-t-2 border-ink md:grid-cols-2 dark:border-night-ink">
          {/* Left column: Money out */}
          <div className="border-b border-ink/25 pb-4 pt-3 md:border-b-0 md:border-r md:border-ink md:pb-3 md:pr-6 dark:border-night-border dark:md:border-night-ink">
            <div className="flex items-baseline justify-between border-b border-paper-hairline pb-2 dark:border-night-border">
              <span className="text-xs font-semibold uppercase tracking-[0.08em] text-ink dark:text-night-ink">
                Money out
              </span>
              <span className="font-mono text-[11px] text-ink-muted dark:text-night-muted">
                DEBIT
              </span>
            </div>

            <div className="mt-3 space-y-3">
              {debits.map((leg, index) => (
                <div
                  key={`${leg.accountLabel}-${index}`}
                  className="flex items-start justify-between gap-3"
                >
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-ink dark:text-night-ink">
                      {leg.accountLabel}
                    </p>
                    {leg.sublabel && (
                      <p className="mt-0.5 break-all font-mono text-[11px] text-ink-muted tabular-figures dark:text-night-muted">
                        {leg.sublabel}
                      </p>
                    )}
                    {leg.meta && (
                      <p className="mt-0.5 font-mono text-[11px] text-ink-muted tabular-figures dark:text-night-muted">
                        {leg.meta}
                      </p>
                    )}
                  </div>
                  <span
                    className={`shrink-0 font-serif font-semibold text-danger tabular-figures dark:text-red-400 ${
                      isHero ? 'text-xl sm:text-2xl' : 'text-lg'
                    }`}
                  >
                    -{leg.amountFormatted}
                  </span>
                </div>
              ))}
            </div>

            <div className="mt-4 flex items-baseline justify-between border-t border-paper-hairline pt-2.5 dark:border-night-border">
              <span className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
                Total debit
              </span>
              <span className="font-mono text-xs font-semibold text-ink tabular-figures dark:text-night-ink">
                {totalDebitFormatted}
              </span>
            </div>
          </div>

          {/* Right column: Money in */}
          <div className="pt-4 pb-2 md:pb-3 md:pl-6 md:pt-3">
            <div className="flex items-baseline justify-between border-b border-paper-hairline pb-2 dark:border-night-border">
              <span className="text-xs font-semibold uppercase tracking-[0.08em] text-ink dark:text-night-ink">
                Money in
              </span>
              <span className="font-mono text-[11px] text-ink-muted dark:text-night-muted">
                CREDIT
              </span>
            </div>

            <div className="mt-3 space-y-3">
              {credits.map((leg, index) => (
                <div
                  key={`${leg.accountLabel}-${index}`}
                  className="flex items-start justify-between gap-3"
                >
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-ink dark:text-night-ink">
                      {leg.accountLabel}
                    </p>
                    {leg.sublabel && (
                      <p className="mt-0.5 break-all font-mono text-[11px] text-ink-muted tabular-figures dark:text-night-muted">
                        {leg.sublabel}
                      </p>
                    )}
                    {leg.meta && (
                      <p className="mt-0.5 font-mono text-[11px] text-ink-muted tabular-figures dark:text-night-muted">
                        {leg.meta}
                      </p>
                    )}
                  </div>
                  <span
                    className={`shrink-0 font-serif font-semibold text-ink tabular-figures dark:text-night-ink ${
                      isHero ? 'text-xl sm:text-2xl' : 'text-lg'
                    }`}
                  >
                    +{leg.amountFormatted}
                  </span>
                </div>
              ))}
            </div>

            <div className="mt-4 flex items-baseline justify-between border-t border-paper-hairline pt-2.5 dark:border-night-border">
              <span className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
                Total credit
              </span>
              <span className="font-mono text-xs font-semibold text-ink tabular-figures dark:text-night-ink">
                {totalCreditFormatted}
              </span>
            </div>
          </div>
        </div>

        {/* Centered Balanced seal */}
        {balanced && (
          <div className="mt-4 flex justify-center border-t border-paper-hairline pt-3.5 dark:border-night-border">
            <span className="inline-flex items-center gap-1.5 rounded-md border border-green-800/25 bg-balanced-soft px-3 py-1 font-mono text-xs font-medium text-balanced tabular-figures dark:border-emerald-800/60 dark:bg-emerald-950/40 dark:text-emerald-300">
              <Check className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />
              <span>
                {balancedSealText ?? `Balanced: ${totalDebitFormatted} = ${totalCreditFormatted}`}
              </span>
            </span>
          </div>
        )}
      </div>
    </div>
  );
}

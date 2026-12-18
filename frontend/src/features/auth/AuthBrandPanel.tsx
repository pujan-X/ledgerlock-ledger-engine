import { Check } from 'lucide-react';

export function AuthBrandPanel() {
  return (
    <aside
      aria-label="LedgerLock architecture summary"
      className="hidden flex-col justify-between rounded-lg bg-ink p-8 text-paper lg:flex dark:border dark:border-night-border"
    >
      <div className="space-y-6">
        <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-brass-dark">
          Double-entry accounting
        </p>

        <h2 className="font-serif text-2xl font-semibold tracking-tight text-white">
          The ledger book, modernised.
        </h2>

        <p className="text-sm leading-relaxed text-paper/75">
          Every wallet movement creates an equal debit and credit pair inside one atomic PostgreSQL
          transaction. Nothing is rounded, overwritten, or silently dropped.
        </p>

        {/* Compact T-account motif inside brand panel */}
        <div className="rounded-lg border border-white/15 bg-ink-hover/70 p-4">
          <div className="mb-2 flex items-center justify-between text-[11px] uppercase tracking-[0.08em] text-paper/65">
            <span>T-Account Preview</span>
            <span className="inline-flex items-center gap-1 rounded bg-balanced-soft px-2 py-0.5 font-mono text-[11px] font-medium text-balanced">
              <Check className="h-3 w-3" strokeWidth={1.5} aria-hidden="true" />
              Balanced
            </span>
          </div>

          <div className="grid grid-cols-2 border-t-2 border-paper/80 text-xs">
            <div className="border-r border-paper/40 py-2.5 pr-3">
              <p className="font-medium text-paper/70">Money out</p>
              <p className="mt-1 font-serif text-base font-semibold text-red-300 tabular-figures">
                -500.00
              </p>
            </div>
            <div className="py-2.5 pl-3">
              <p className="font-medium text-paper/70">Money in</p>
              <p className="mt-1 font-serif text-base font-semibold text-white tabular-figures">
                +500.00
              </p>
            </div>
          </div>
        </div>
      </div>

      <p className="mt-8 border-t border-white/10 pt-4 font-mono text-[11px] text-paper/65">
        Demo sandbox only · Fake test funds · Stateless JWT + rotating refresh tokens
      </p>
    </aside>
  );
}

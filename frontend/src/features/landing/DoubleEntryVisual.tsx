export function DoubleEntryVisual() {
  return (
    <figure
      className="rounded-lg border border-paper-border bg-white p-5 dark:border-charcoal-border dark:bg-charcoal-surface"
      aria-label="Static double-entry T-account diagram showing 500.00 in Money out matching 500.00 in Money in"
    >
      <div className="mb-3 flex items-center justify-between gap-2 border-b border-paper-hairline pb-2.5 dark:border-charcoal-border">
        <span className="text-xs font-medium uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
          Transaction T-Account
        </span>
        <span className="inline-flex items-center gap-1.5 rounded-md border border-green-800/25 bg-ledger-soft px-2 py-0.5 font-mono text-xs font-medium text-ledger tabular-figures dark:border-emerald-800/60 dark:bg-emerald-950/50 dark:text-emerald-300">
          <svg className="h-3.5 w-3.5" viewBox="0 0 16 16" fill="none" aria-hidden="true">
            <path
              d="M3.5 8.5L6.5 11.5L12.5 4.5"
              stroke="currentColor"
              strokeWidth="1.75"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </svg>
          <span>Balanced: 500.00 = 500.00</span>
        </span>
      </div>

      <svg
        viewBox="0 0 460 198"
        role="img"
        aria-label="Two-column T-account ledger: Money out Debit Wallet A 500.00 INR on the left, Money in Credit Wallet B 500.00 INR on the right, both totaling 500.00."
        className="w-full text-paper-ink dark:text-charcoal-ink"
      >
        {/* Top horizontal rule of the T */}
        <line
          x1="8"
          y1="34"
          x2="452"
          y2="34"
          className="stroke-paper-ink dark:stroke-charcoal-ink"
          strokeWidth="1.5"
        />
        {/* Vertical center rule of the T */}
        <line
          x1="230"
          y1="10"
          x2="230"
          y2="188"
          className="stroke-paper-ink dark:stroke-charcoal-ink"
          strokeWidth="1.5"
        />

        {/* Column headers */}
        <text
          x="18"
          y="22"
          className="fill-paper-ink text-[12px] font-semibold dark:fill-charcoal-ink"
        >
          Money out
        </text>
        <text
          x="216"
          y="22"
          textAnchor="end"
          className="fill-paper-muted text-[11px] font-medium dark:fill-charcoal-muted"
        >
          DEBIT
        </text>

        <text
          x="244"
          y="22"
          className="fill-paper-ink text-[12px] font-semibold dark:fill-charcoal-ink"
        >
          Money in
        </text>
        <text
          x="442"
          y="22"
          textAnchor="end"
          className="fill-paper-muted text-[11px] font-medium dark:fill-charcoal-muted"
        >
          CREDIT
        </text>

        {/* Left entry row */}
        <text
          x="18"
          y="64"
          className="fill-paper-ink text-[12px] font-medium dark:fill-charcoal-ink"
        >
          Wallet A
        </text>
        <text x="18" y="82" className="fill-paper-muted text-[11px] dark:fill-charcoal-muted">
          Transfer sender
        </text>
        <text
          x="216"
          y="64"
          textAnchor="end"
          className="fill-red-700 font-mono text-[12px] font-medium tabular-figures dark:fill-red-400"
        >
          500.00
        </text>

        {/* Right entry row */}
        <text
          x="244"
          y="64"
          className="fill-paper-ink text-[12px] font-medium dark:fill-charcoal-ink"
        >
          Wallet B
        </text>
        <text x="244" y="82" className="fill-paper-muted text-[11px] dark:fill-charcoal-muted">
          Transfer recipient
        </text>
        <text
          x="442"
          y="64"
          textAnchor="end"
          className="fill-ledger font-mono text-[12px] font-medium tabular-figures dark:fill-emerald-400"
        >
          500.00
        </text>

        {/* Totals divider */}
        <line
          x1="8"
          y1="146"
          x2="452"
          y2="146"
          className="stroke-paper-border dark:stroke-charcoal-border"
          strokeWidth="1"
        />

        {/* Totals row */}
        <text
          x="18"
          y="170"
          className="fill-paper-muted text-[11px] font-medium uppercase dark:fill-charcoal-muted"
        >
          Total
        </text>
        <text
          x="216"
          y="170"
          textAnchor="end"
          className="fill-paper-ink font-mono text-[13px] font-semibold tabular-figures dark:fill-charcoal-ink"
        >
          500.00
        </text>

        <text
          x="244"
          y="170"
          className="fill-paper-muted text-[11px] font-medium uppercase dark:fill-charcoal-muted"
        >
          Total
        </text>
        <text
          x="442"
          y="170"
          textAnchor="end"
          className="fill-paper-ink font-mono text-[13px] font-semibold tabular-figures dark:fill-charcoal-ink"
        >
          500.00
        </text>
      </svg>

      <figcaption className="mt-2 border-t border-paper-hairline pt-2.5 text-xs text-paper-muted dark:border-charcoal-border dark:text-charcoal-muted">
        One transfer writes two immutable entries inside the same database lock. Sum of debits
        always equals sum of credits.
      </figcaption>
    </figure>
  );
}

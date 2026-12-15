export function DemoBanner() {
  return (
    <div
      role="region"
      aria-label="Demo environment notice"
      className="border-b border-paper-border bg-paper-subtle px-4 py-1.5 text-center text-xs text-paper-muted dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-muted"
    >
      <div className="mx-auto max-w-6xl">
        <span>Demo only. Fake money. Do not enter real personal or financial data.</span>
      </div>
    </div>
  );
}

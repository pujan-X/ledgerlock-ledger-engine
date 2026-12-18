export function DemoBanner() {
  return (
    <div
      role="region"
      aria-label="Demo environment notice"
      className="w-full overflow-hidden border-b border-ink/15 bg-ink px-4 py-1.5 text-center text-paper/90 dark:border-night-border dark:bg-night-surface dark:text-night-muted"
    >
      <p className="mx-auto max-w-6xl truncate font-mono text-[11px] leading-tight sm:text-xs">
        Demo only. Fake money. Do not enter real personal or financial data.
      </p>
    </div>
  );
}

import { ShieldAlert } from 'lucide-react';

export function DemoBanner() {
  return (
    <div
      role="region"
      aria-label="Demo environment notice"
      className="border-b border-amber-500/25 bg-amber-500/10 px-4 py-2 text-center text-xs font-medium text-amber-950 dark:bg-amber-950/40 dark:text-amber-200"
    >
      <div className="mx-auto flex max-w-6xl items-center justify-center gap-2">
        <ShieldAlert
          className="h-3.5 w-3.5 shrink-0 text-amber-600 dark:text-amber-400"
          aria-hidden="true"
        />
        <span>Demo only. Fake money. Do not enter real personal or financial data.</span>
      </div>
    </div>
  );
}

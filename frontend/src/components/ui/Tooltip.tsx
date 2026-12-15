import { useId, useState } from 'react';
import { HelpCircle } from 'lucide-react';

interface TooltipProps {
  label: string;
  explanation: string;
}

export function Tooltip({ label, explanation }: TooltipProps) {
  const [open, setOpen] = useState(false);
  const tooltipId = useId();

  return (
    <span className="relative inline-flex items-center align-middle">
      <button
        type="button"
        aria-label={`What is ${label}?`}
        aria-expanded={open}
        aria-describedby={open ? tooltipId : undefined}
        onClick={() => {
          setOpen((prev) => !prev);
        }}
        onMouseEnter={() => {
          setOpen(true);
        }}
        onMouseLeave={() => {
          setOpen(false);
        }}
        onBlur={() => {
          setOpen(false);
        }}
        className="inline-flex h-6 w-6 items-center justify-center rounded-md text-paper-muted transition-colors duration-150 hover:bg-paper-subtle hover:text-ledger dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-ledger-darkAccent"
      >
        <HelpCircle className="h-3.5 w-3.5" aria-hidden="true" />
      </button>
      {open && (
        <span
          id={tooltipId}
          role="tooltip"
          className="absolute bottom-full left-1/2 z-40 mb-2 w-64 -translate-x-1/2 rounded-md border border-paper-border bg-white p-3 text-left text-xs leading-relaxed text-paper-ink shadow-sm dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink"
        >
          <span className="mb-0.5 block font-semibold text-ledger dark:text-ledger-darkAccent">
            {label}
          </span>
          {explanation}
        </span>
      )}
    </span>
  );
}

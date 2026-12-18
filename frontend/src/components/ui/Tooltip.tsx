import { useEffect, useId, useState } from 'react';
import { HelpCircle } from 'lucide-react';

interface TooltipProps {
  label: string;
  explanation: string;
}

export function Tooltip({ label, explanation }: TooltipProps) {
  const [open, setOpen] = useState(false);
  const tooltipId = useId();

  useEffect(() => {
    if (!open) {
      return;
    }
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false);
      }
    };
    window.addEventListener('keydown', handleKey);
    return () => {
      window.removeEventListener('keydown', handleKey);
    };
  }, [open]);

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
        className="-my-2 inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-md text-paper-muted transition-colors duration-150 hover:bg-paper-subtle hover:text-ledger dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-emerald-400"
      >
        <HelpCircle className="h-3.5 w-3.5" aria-hidden="true" />
      </button>
      {open && (
        <span
          id={tooltipId}
          role="tooltip"
          className="absolute bottom-full left-0 z-40 mb-1 w-64 max-w-[calc(100vw-2rem)] rounded-md border border-paper-border bg-white p-3 text-left text-xs leading-relaxed text-paper-ink shadow-sm sm:left-1/2 sm:-translate-x-1/2 dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink"
        >
          <span className="mb-0.5 block font-semibold text-ledger dark:text-emerald-400">
            {label}
          </span>
          {explanation}
        </span>
      )}
    </span>
  );
}

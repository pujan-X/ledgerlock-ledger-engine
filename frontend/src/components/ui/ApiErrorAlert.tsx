import { AlertCircle, ChevronDown } from 'lucide-react';
import type { LedgerApiError } from '../../api/errors';

interface ApiErrorAlertProps {
  error: LedgerApiError | null;
  retryCountdown?: number;
}

export function ApiErrorAlert({ error, retryCountdown = 0 }: ApiErrorAlertProps) {
  if (!error) {
    return null;
  }

  return (
    <div
      role="alert"
      className="rounded-lg border border-danger/30 bg-danger-soft p-3.5 text-sm text-danger dark:border-red-900 dark:bg-red-950/30 dark:text-red-300"
    >
      <div className="flex items-start gap-2.5">
        <AlertCircle
          className="mt-0.5 h-4 w-4 shrink-0 text-danger dark:text-red-400"
          strokeWidth={1.5}
          aria-hidden="true"
        />
        <div className="min-w-0 flex-1">
          <p className="font-medium">
            {retryCountdown > 0
              ? `Too many attempts, try again in ${retryCountdown}s.`
              : error.friendlyMessage}
          </p>
          {error.code === 'UNAUTHORIZED' && (
            <p className="mt-1 text-xs opacity-90">
              For security, accounts lock for 15 minutes after 5 unsuccessful tries, and we return
              the same response whether an email exists or not.
            </p>
          )}
          {(error.requestId || error.code === 'CORS_REJECTED' || error.code) && (
            <details className="mt-2 text-xs opacity-90">
              <summary className="inline-flex min-h-[32px] cursor-pointer items-center gap-1 font-medium">
                <span>Technical details</span>
                <ChevronDown className="h-3 w-3" strokeWidth={1.5} aria-hidden="true" />
              </summary>
              <div className="mt-1.5 space-y-0.5 font-mono tabular-figures">
                <p>code: {error.code}</p>
                {error.detail && <p>detail: {error.detail}</p>}
                {error.requestId && <p>requestId: {error.requestId}</p>}
              </div>
            </details>
          )}
        </div>
      </div>
    </div>
  );
}

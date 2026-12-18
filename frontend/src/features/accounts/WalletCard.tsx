import { Check, Copy, FileSpreadsheet } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import type { AccountResponse } from '../../api/client';
import { Badge, type BadgeTone } from '../../components/ui/Badge';
import { Card } from '../../components/ui/Card';
import { useToast } from '../../components/ui/toastContext';
import { maskAccountId, shortAccountId } from '../../lib/formatId';
import { formatCurrencyDisplay } from '../../lib/money';

function statusTone(status?: AccountResponse['status']): BadgeTone {
  if (status === 'ACTIVE') return 'balanced';
  if (status === 'FROZEN') return 'brass';
  if (status === 'CLOSED') return 'rose';
  return 'neutral';
}

interface WalletCardProps {
  account: AccountResponse;
  currentUserId?: string;
}

export function WalletCard({ account, currentUserId }: WalletCardProps) {
  const { pushToast } = useToast();
  const [copied, setCopied] = useState(false);

  const accountId = account.id ?? '';
  const currency = account.currency ?? 'USD';
  const status = account.status ?? 'ACTIVE';
  const shortId = shortAccountId(accountId);
  const ownerShort = account.ownerId ? shortAccountId(account.ownerId) : undefined;
  const isDifferentOwner = Boolean(
    currentUserId && account.ownerId && account.ownerId !== currentUserId,
  );

  const handleCopyId = async () => {
    if (!accountId) {
      return;
    }
    try {
      await navigator.clipboard.writeText(accountId);
      setCopied(true);
      pushToast({
        tone: 'info',
        title: 'Account ID copied',
        description: 'Share this ID if another person wants to send test money to your wallet.',
      });
      window.setTimeout(() => {
        setCopied(false);
      }, 2000);
    } catch {
      pushToast({
        tone: 'error',
        title: 'Could not copy ID automatically',
        description: accountId,
      });
    }
  };

  return (
    <Card className="flex flex-col justify-between gap-4">
      <div className="space-y-4">
        {/* Top bar: wallet title + currency/status badges */}
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-1.5">
              <h3 className="truncate text-base font-semibold text-ink dark:text-night-ink">
                {account.name ?? 'Unnamed wallet'}
              </h3>
              <span className="font-mono text-xs text-ink-muted tabular-figures dark:text-night-muted">
                #{shortId}
              </span>
            </div>
            <p className="mt-0.5 text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted">
              {currency} Account
              {isDifferentOwner && ownerShort ? ` · Owner ${ownerShort}` : ''}
            </p>
          </div>
          <div className="flex shrink-0 items-center gap-1.5">
            <Badge tone="neutral">{currency}</Badge>
            <Badge tone={statusTone(status)}>{status}</Badge>
          </div>
        </div>

        {/* Large Serif Balance */}
        <div className="border-y border-paper-hairline py-3 dark:border-night-border">
          <span className="block text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
            Available balance
          </span>
          <p className="mt-1 font-serif text-3xl font-semibold tracking-tight text-ink tabular-figures dark:text-night-ink">
            {formatCurrencyDisplay(account.balance, currency)}
          </p>
        </div>

        {/* Masked Account ID + Copy + Statement link */}
        <div className="flex items-center justify-between gap-2 rounded-lg border border-paper-hairline bg-paper px-3 py-2 dark:border-night-border dark:bg-night">
          <div className="min-w-0">
            <span className="block text-[10px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
              Account ID
            </span>
            <span
              className="block truncate font-mono text-xs text-ink tabular-figures dark:text-night-ink"
              title={accountId}
              data-account-id={accountId}
            >
              {maskAccountId(accountId)}
            </span>
          </div>
          <div className="flex shrink-0 items-center gap-1">
            <button
              type="button"
              onClick={() => void handleCopyId()}
              aria-label={`Copy account ID for ${account.name ?? 'wallet'}`}
              className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center gap-1 rounded-lg border border-paper-border bg-paper-card px-2.5 text-xs font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
            >
              {copied ? (
                <>
                  <Check
                    className="h-3.5 w-3.5 text-balanced dark:text-emerald-400"
                    strokeWidth={1.5}
                    aria-hidden="true"
                  />
                  <span>Copied</span>
                </>
              ) : (
                <>
                  <Copy className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />
                  <span>Copy</span>
                </>
              )}
            </button>
            <Link
              to={`/app/statements?accountId=${encodeURIComponent(accountId)}`}
              aria-label={`Statement for ${account.name ?? 'wallet'}`}
              className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-lg px-2 text-xs font-medium text-brass-ink hover:bg-paper-subtle hover:underline dark:text-brass-dark dark:hover:bg-night-elevated"
            >
              <FileSpreadsheet className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
            </Link>
          </div>
        </div>
      </div>

      {/* Exactly two primary/secondary action buttons */}
      <div className="grid grid-cols-2 gap-2.5">
        <Link
          to={`/app/deposit?accountId=${encodeURIComponent(accountId)}`}
          className="inline-flex min-h-[44px] items-center justify-center rounded-lg border border-paper-border bg-paper-card px-3 text-xs font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
        >
          Add test money
        </Link>
        <Link
          to={`/app/transfer?fromAccountId=${encodeURIComponent(accountId)}`}
          className="inline-flex min-h-[44px] items-center justify-center rounded-lg bg-ink px-3 text-xs font-medium text-white transition-colors duration-150 hover:bg-ink-hover dark:bg-night-ink dark:text-ink dark:hover:bg-white"
        >
          Send money
        </Link>
      </div>
    </Card>
  );
}

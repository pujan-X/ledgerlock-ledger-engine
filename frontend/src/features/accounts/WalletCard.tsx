import { Check, Copy } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import type { AccountResponse } from '../../api/client';
import { Badge, type BadgeTone } from '../../components/ui/Badge';
import { Card } from '../../components/ui/Card';
import { useToast } from '../../components/ui/toastContext';
import { formatCurrencyDisplay } from '../../lib/money';

function statusTone(status?: AccountResponse['status']): BadgeTone {
  if (status === 'ACTIVE') return 'balanced';
  if (status === 'FROZEN') return 'amber';
  if (status === 'CLOSED') return 'rose';
  return 'neutral';
}

export function WalletCard({ account }: { account: AccountResponse }) {
  const { pushToast } = useToast();
  const [copied, setCopied] = useState(false);

  const accountId = account.id ?? '';
  const currency = account.currency ?? 'USD';
  const status = account.status ?? 'ACTIVE';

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
      <div className="space-y-3">
        <div className="flex items-start justify-between gap-2">
          <div className="min-w-0">
            <h3 className="truncate text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
              {account.name ?? 'Unnamed wallet'}
            </h3>
            <p className="mt-0.5 font-mono text-xs text-paper-muted dark:text-charcoal-muted">
              {currency} · Wallet
            </p>
          </div>
          <Badge tone={statusTone(status)}>{status}</Badge>
        </div>

        <p className="font-mono text-2xl font-semibold tracking-tight text-paper-ink tabular-figures dark:text-charcoal-ink">
          {formatCurrencyDisplay(account.balance, currency)}
        </p>

        <div className="flex items-center justify-between gap-2 rounded-md border border-paper-hairline bg-paper px-2.5 py-2 dark:border-charcoal-border dark:bg-charcoal">
          <div className="min-w-0">
            <span className="block text-[11px] font-medium uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
              Account ID
            </span>
            <span className="block truncate font-mono text-xs text-paper-ink tabular-figures dark:text-charcoal-ink">
              {accountId}
            </span>
          </div>
          <button
            type="button"
            onClick={() => void handleCopyId()}
            aria-label={`Copy account ID for ${account.name ?? 'wallet'}`}
            className="inline-flex min-h-[44px] min-w-[44px] shrink-0 items-center justify-center gap-1 rounded-md border border-paper-border bg-white px-2.5 text-xs font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
          >
            {copied ? (
              <>
                <Check
                  className="h-3.5 w-3.5 text-ledger dark:text-emerald-400"
                  aria-hidden="true"
                />
                <span>Copied</span>
              </>
            ) : (
              <>
                <Copy className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Copy</span>
              </>
            )}
          </button>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2 border-t border-paper-hairline pt-3 dark:border-charcoal-border">
        <Link
          to={`/app/deposit?accountId=${encodeURIComponent(accountId)}`}
          className="inline-flex min-h-[44px] flex-1 items-center justify-center rounded-md border border-paper-border bg-white px-3 text-xs font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
        >
          Add test money
        </Link>
        <Link
          to={`/app/transfer?fromAccountId=${encodeURIComponent(accountId)}`}
          className="inline-flex min-h-[44px] flex-1 items-center justify-center rounded-md bg-ledger px-3 text-xs font-medium text-white transition-colors hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
        >
          Send money
        </Link>
        <Link
          to={`/app/statements?accountId=${encodeURIComponent(accountId)}`}
          className="inline-flex min-h-[44px] items-center justify-center rounded-md px-2.5 text-xs font-medium text-paper-muted transition-colors hover:bg-paper-subtle hover:text-paper-ink dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink"
        >
          Statement
        </Link>
      </div>
    </Card>
  );
}

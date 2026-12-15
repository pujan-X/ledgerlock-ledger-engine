import { useQuery } from '@tanstack/react-query';
import { Check, Info, RefreshCw } from 'lucide-react';
import { Link, useParams } from 'react-router-dom';
import { apiClient, type AccountResponse, type LedgerEntryResponse } from '../../api/client';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Badge, type BadgeTone } from '../../components/ui/Badge';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Skeleton } from '../../components/ui/Skeleton';
import { Tooltip } from '../../components/ui/Tooltip';
import { formatTimestamp } from '../../lib/date';
import {
  formatCurrencyDisplay,
  formatPlainDecimal,
  parseDecimalToScale4BigInt,
  sumDecimalStrings,
} from '../../lib/money';
import { useAccountsQuery } from '../accounts/useAccountsQuery';

function statusTone(status?: string): BadgeTone {
  if (status === 'POSTED') return 'balanced';
  if (status === 'REVERSED') return 'amber';
  if (status === 'FAILED') return 'rose';
  return 'neutral';
}

function resolveAccountDisplay(
  entry: LedgerEntryResponse,
  txType: string | undefined,
  accountMap: Map<string, AccountResponse>,
): { label: string; currency?: string; isVault: boolean } {
  const id = entry.accountId ?? '';
  const known = accountMap.get(id);

  if (known && known.type === 'CUSTOMER_WALLET') {
    return {
      label: known.name ?? id,
      currency: known.currency,
      isVault: false,
    };
  }

  const isDepositVault = txType === 'DEPOSIT' && entry.direction === 'DEBIT';
  const isWithdrawalVault = txType === 'WITHDRAWAL' && entry.direction === 'CREDIT';
  if (isDepositVault || isWithdrawalVault || (known && known.type === 'ASSET')) {
    return {
      label: 'Demo bank vault',
      currency: known?.currency,
      isVault: true,
    };
  }

  return {
    label: known?.name ?? (id ? `Account ${id}` : 'Unknown account'),
    currency: known?.currency,
    isVault: false,
  };
}

export function TransactionDetailPage() {
  const { id = '' } = useParams<{ id: string }>();

  const accountsQuery = useAccountsQuery();
  const accountMap = new Map<string, AccountResponse>();
  for (const acc of accountsQuery.data?.content ?? []) {
    if (acc.id) {
      accountMap.set(acc.id, acc);
    }
  }

  const txQuery = useQuery({
    queryKey: ['transaction', id],
    queryFn: () => apiClient.getTransaction(id),
    enabled: Boolean(id),
  });

  const tx = txQuery.data;
  const entries = tx?.entries ?? [];
  const debits = entries.filter((e) => e.direction === 'DEBIT');
  const credits = entries.filter((e) => e.direction === 'CREDIT');

  const debitTotalStr = sumDecimalStrings(debits.map((e) => e.amount));
  const creditTotalStr = sumDecimalStrings(credits.map((e) => e.amount));
  const isBalanced =
    entries.length >= 2 &&
    parseDecimalToScale4BigInt(debitTotalStr) === parseDecimalToScale4BigInt(creditTotalStr) &&
    parseDecimalToScale4BigInt(debitTotalStr) > 0n;

  const resolvedCurrency = entries
    .map((e) => (e.accountId ? accountMap.get(e.accountId)?.currency : undefined))
    .find((c): c is string => Boolean(c));

  const formatMoney = (val: string | number | undefined) =>
    resolvedCurrency ? formatCurrencyDisplay(val, resolvedCurrency) : formatPlainDecimal(val);

  const txError = txQuery.error instanceof LedgerApiError ? txQuery.error : null;

  return (
    <div className="mx-auto max-w-4xl space-y-6 px-4 py-8 sm:px-6">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-paper-border pb-4 dark:border-charcoal-border">
        <div>
          <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
            Double-entry receipt
          </p>
          <h1 className="mt-1 text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
            Transaction detail
          </h1>
          <p className="mt-1 text-sm text-paper-muted dark:text-charcoal-muted">
            Every transaction records balanced debit and credit legs inside an append-only ledger.
          </p>
        </div>

        <Link
          to="/app/statements"
          className="inline-flex min-h-[44px] items-center rounded-md border border-paper-border bg-white px-4 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
        >
          Back to statements
        </Link>
      </div>

      {txQuery.isLoading ? (
        <Card className="space-y-4">
          <Skeleton className="h-8 w-64" />
          <div className="grid gap-4 md:grid-cols-2">
            <Skeleton className="h-36" />
            <Skeleton className="h-36" />
          </div>
          <Skeleton className="h-28" />
        </Card>
      ) : txQuery.isError || !tx ? (
        <Card className="space-y-4">
          <ApiErrorAlert
            error={
              txError ??
              new LedgerApiError({
                status: 404,
                code: 'RESOURCE_NOT_FOUND',
                title: 'Not Found',
                detail: 'Transaction could not be loaded.',
                friendlyMessage: 'We could not find that transaction.',
              })
            }
          />
          <div className="flex gap-2">
            <Button
              variant="secondary"
              size="sm"
              onClick={() => void txQuery.refetch()}
              leftIcon={<RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
            >
              Retry
            </Button>
          </div>
        </Card>
      ) : (
        <>
          {/* Summary header & Balanced badge */}
          <Card className="space-y-5">
            <div className="flex flex-wrap items-center justify-between gap-3 border-b border-paper-hairline pb-4 dark:border-charcoal-border">
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone="neutral">{tx.type ?? 'TRANSACTION'}</Badge>
                <Badge tone={statusTone(tx.status)}>{tx.status ?? 'POSTED'}</Badge>
                <span className="font-mono text-xs text-paper-muted tabular-figures dark:text-charcoal-muted">
                  {formatTimestamp(tx.createdAt)}
                </span>
              </div>

              {isBalanced && (
                <div className="inline-flex items-center gap-1.5 rounded-md border border-green-800/25 bg-ledger-soft px-3 py-1 font-mono text-xs font-medium text-ledger tabular-figures dark:border-emerald-800/60 dark:bg-emerald-950/50 dark:text-emerald-300">
                  <Check className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>
                    Balanced: {formatPlainDecimal(debitTotalStr)} ={' '}
                    {formatPlainDecimal(creditTotalStr)}
                  </span>
                </div>
              )}
            </div>

            {(tx.type === 'DEPOSIT' || tx.type === 'WITHDRAWAL') && (
              <div className="flex items-start gap-2 rounded-md border border-paper-border bg-paper px-3.5 py-2.5 text-xs text-paper-muted dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-muted">
                <Info className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                <span>
                  The opposing side of every {tx.type.toLowerCase()} is the{' '}
                  <strong className="text-paper-ink dark:text-charcoal-ink">Demo bank vault</strong>{' '}
                  (system settlement account), so total balances across the entire ledger always net
                  to zero.
                </span>
              </div>
            )}

            {/* Side-by-side double-entry legs */}
            <div className="grid gap-4 md:grid-cols-2">
              <div className="space-y-3 rounded-md border border-paper-border bg-paper p-4 dark:border-charcoal-border dark:bg-charcoal">
                <div className="flex items-center justify-between border-b border-paper-hairline pb-2 dark:border-charcoal-border">
                  <span className="text-xs font-semibold uppercase tracking-wider text-paper-ink dark:text-charcoal-ink">
                    Money out (Debit)
                  </span>
                  <span className="font-mono text-xs font-medium text-red-700 tabular-figures dark:text-red-400">
                    -{formatMoney(debitTotalStr)}
                  </span>
                </div>
                {debits.map((entry) => {
                  const target = resolveAccountDisplay(entry, tx.type, accountMap);
                  return (
                    <div key={entry.id ?? entry.accountId} className="space-y-1.5 text-xs">
                      <p className="font-medium text-paper-ink dark:text-charcoal-ink">
                        Money out of {target.label}
                      </p>
                      <p className="font-mono text-base font-semibold text-red-700 tabular-figures dark:text-red-400">
                        -{formatMoney(entry.amount)}
                      </p>
                      <p className="break-all font-mono text-[11px] text-paper-muted tabular-figures dark:text-charcoal-muted">
                        Account ID: {entry.accountId}
                      </p>
                      {!target.isVault && (
                        <p className="font-mono text-[11px] text-paper-muted tabular-figures dark:text-charcoal-muted">
                          Balance after: {formatMoney(entry.balanceAfter)}
                        </p>
                      )}
                    </div>
                  );
                })}
              </div>

              <div className="space-y-3 rounded-md border border-paper-border bg-paper p-4 dark:border-charcoal-border dark:bg-charcoal">
                <div className="flex items-center justify-between border-b border-paper-hairline pb-2 dark:border-charcoal-border">
                  <span className="text-xs font-semibold uppercase tracking-wider text-paper-ink dark:text-charcoal-ink">
                    Money in (Credit)
                  </span>
                  <span className="font-mono text-xs font-medium text-ledger tabular-figures dark:text-emerald-400">
                    +{formatMoney(creditTotalStr)}
                  </span>
                </div>
                {credits.map((entry) => {
                  const target = resolveAccountDisplay(entry, tx.type, accountMap);
                  return (
                    <div key={entry.id ?? entry.accountId} className="space-y-1.5 text-xs">
                      <p className="font-medium text-paper-ink dark:text-charcoal-ink">
                        Money into {target.label}
                      </p>
                      <p className="font-mono text-base font-semibold text-ledger tabular-figures dark:text-emerald-400">
                        +{formatMoney(entry.amount)}
                      </p>
                      <p className="break-all font-mono text-[11px] text-paper-muted tabular-figures dark:text-charcoal-muted">
                        Account ID: {entry.accountId}
                      </p>
                      {!target.isVault && (
                        <p className="font-mono text-[11px] text-paper-muted tabular-figures dark:text-charcoal-muted">
                          Balance after: {formatMoney(entry.balanceAfter)}
                        </p>
                      )}
                    </div>
                  );
                })}
              </div>
            </div>

            {/* Transaction metadata */}
            <dl className="grid gap-3 rounded-md border border-paper-hairline bg-paper p-4 text-xs sm:grid-cols-2 dark:border-charcoal-border dark:bg-charcoal">
              <div>
                <dt className="text-paper-muted dark:text-charcoal-muted">Transaction ID</dt>
                <dd className="mt-0.5 break-all font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                  {tx.id}
                </dd>
              </div>
              <div>
                <dt className="flex items-center gap-1 text-paper-muted dark:text-charcoal-muted">
                  <span>Idempotency-Key</span>
                  <Tooltip
                    label="Idempotency-Key"
                    explanation="Unique safety key supplied with this request so retries return this exact transaction instead of creating duplicates."
                  />
                </dt>
                <dd className="mt-0.5 break-all font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                  {tx.idempotencyKey ?? '—'}
                </dd>
              </div>
              <div>
                <dt className="text-paper-muted dark:text-charcoal-muted">Request ID</dt>
                <dd className="mt-0.5 break-all font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                  {tx.requestId ?? '—'}
                </dd>
              </div>
              <div>
                <dt className="text-paper-muted dark:text-charcoal-muted">Timestamp</dt>
                <dd className="mt-0.5 font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                  {formatTimestamp(tx.createdAt)}
                </dd>
              </div>
              {tx.description && (
                <div>
                  <dt className="text-paper-muted dark:text-charcoal-muted">Description</dt>
                  <dd className="mt-0.5 text-paper-ink dark:text-charcoal-ink">{tx.description}</dd>
                </div>
              )}
              {tx.reference && (
                <div>
                  <dt className="text-paper-muted dark:text-charcoal-muted">Reference</dt>
                  <dd className="mt-0.5 font-mono text-paper-ink dark:text-charcoal-ink">
                    {tx.reference}
                  </dd>
                </div>
              )}
              {tx.reversalOf && (
                <div className="sm:col-span-2">
                  <dt className="text-paper-muted dark:text-charcoal-muted">Reversal of</dt>
                  <dd className="mt-0.5 font-mono">
                    <Link
                      to={`/app/transactions/${encodeURIComponent(tx.reversalOf)}`}
                      className="text-ledger hover:underline dark:text-emerald-400"
                    >
                      {tx.reversalOf}
                    </Link>
                  </dd>
                </div>
              )}
            </dl>
          </Card>
        </>
      )}
    </div>
  );
}

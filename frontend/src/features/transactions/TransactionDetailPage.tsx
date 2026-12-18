import { useQuery } from '@tanstack/react-query';
import { Clock, Info, KeyRound, RefreshCw, Tag } from 'lucide-react';
import { Link, useParams } from 'react-router-dom';
import { apiClient, type AccountResponse, type LedgerEntryResponse } from '../../api/client';
import { LedgerApiError } from '../../api/errors';
import { TAccountMotif, type TAccountLeg } from '../../components/ledger/TAccountMotif';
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
  if (status === 'REVERSED') return 'brass';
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

  const debitLegs: TAccountLeg[] = debits.map((entry) => {
    const target = resolveAccountDisplay(entry, tx?.type, accountMap);
    return {
      accountLabel: `Money out of ${target.label}`,
      sublabel: entry.accountId ? `Account ID: ${entry.accountId}` : undefined,
      meta: !target.isVault ? `Balance after: ${formatMoney(entry.balanceAfter)}` : undefined,
      amountFormatted: formatMoney(entry.amount),
    };
  });

  const creditLegs: TAccountLeg[] = credits.map((entry) => {
    const target = resolveAccountDisplay(entry, tx?.type, accountMap);
    return {
      accountLabel: `Money into ${target.label}`,
      sublabel: entry.accountId ? `Account ID: ${entry.accountId}` : undefined,
      meta: !target.isVault ? `Balance after: ${formatMoney(entry.balanceAfter)}` : undefined,
      amountFormatted: formatMoney(entry.amount),
    };
  });

  const txError = txQuery.error instanceof LedgerApiError ? txQuery.error : null;

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-4 py-6 sm:px-6 sm:py-8">
      {/* Header */}
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-paper-border pb-5 dark:border-night-border">
        <div>
          <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
            Double-entry receipt
          </p>
          <h1 className="mt-1 font-serif text-2xl font-semibold tracking-tight text-ink sm:text-3xl dark:text-night-ink">
            Transaction detail
          </h1>
          <p className="mt-1 text-sm text-ink-muted dark:text-night-muted">
            Two equal and opposite ledger entries posted inside one locked database transaction.
          </p>
        </div>

        <Link
          to="/app/statements"
          className="inline-flex min-h-[44px] items-center rounded-lg border border-paper-border bg-paper-card px-4 text-sm font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
        >
          Back to statements
        </Link>
      </div>

      {txQuery.isLoading ? (
        <Card className="space-y-4">
          <Skeleton className="h-8 w-64" />
          <Skeleton className="h-56 w-full" />
          <Skeleton className="h-24 w-full" />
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
          <div>
            <Button
              variant="secondary"
              size="sm"
              onClick={() => void txQuery.refetch()}
              leftIcon={<RefreshCw className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />}
            >
              Retry
            </Button>
          </div>
        </Card>
      ) : (
        <>
          {/* Status bar */}
          <div className="flex flex-wrap items-center gap-2">
            <Badge tone="neutral">{tx.type ?? 'TRANSACTION'}</Badge>
            <Badge tone={statusTone(tx.status)}>{tx.status ?? 'POSTED'}</Badge>
            <span className="font-mono text-xs text-ink-muted tabular-figures dark:text-night-muted">
              {formatTimestamp(tx.createdAt)}
            </span>
          </div>

          {(tx.type === 'DEPOSIT' || tx.type === 'WITHDRAWAL') && (
            <div className="flex items-start gap-2 rounded-lg border border-paper-border bg-paper-card px-4 py-3 text-xs text-ink-muted shadow-ledger dark:border-night-border dark:bg-night-surface dark:text-night-muted">
              <Info className="mt-0.5 h-3.5 w-3.5 shrink-0" strokeWidth={1.5} aria-hidden="true" />
              <span>
                The opposing side of every {tx.type.toLowerCase()} is the{' '}
                <strong className="text-ink dark:text-night-ink">Demo bank vault</strong> (system
                settlement account), so total balances across the entire ledger always net to zero.
              </span>
            </div>
          )}

          {/* HERO: Double-Entry T-Account */}
          <TAccountMotif
            title={`${tx.type ?? 'TRANSACTION'} · T-Account Ledger Proof`}
            badgeText={resolvedCurrency ? `${resolvedCurrency} Ledger` : undefined}
            debits={debitLegs}
            credits={creditLegs}
            totalDebitFormatted={formatPlainDecimal(debitTotalStr)}
            totalCreditFormatted={formatPlainDecimal(creditTotalStr)}
            balanced={isBalanced}
            balancedSealText={`Balanced: ${formatPlainDecimal(debitTotalStr)} = ${formatPlainDecimal(creditTotalStr)}`}
            size="hero"
          />

          {/* Metadata timeline strip */}
          <Card aria-label="Transaction metadata">
            <div className="mb-4 flex items-center gap-1.5">
              <h2 className="text-xs font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
                Audit &amp; Idempotency Trail
              </h2>
              <Tooltip
                label="Audit trail"
                explanation="Every transaction persists its caller-scoped Idempotency-Key, HTTP X-Request-ID correlation token, and commit timestamp."
              />
            </div>

            <dl className="grid gap-4 border-l-2 border-paper-border pl-4 sm:grid-cols-2 lg:grid-cols-4 dark:border-night-border">
              <div>
                <dt className="flex items-center gap-1 text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted">
                  <Tag className="h-3 w-3" strokeWidth={1.5} aria-hidden="true" />
                  <span>Transaction ID</span>
                </dt>
                <dd className="mt-1 break-all font-mono text-xs text-ink tabular-figures dark:text-night-ink">
                  {tx.id}
                </dd>
              </div>

              <div>
                <dt className="flex items-center gap-1 text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted">
                  <KeyRound className="h-3 w-3" strokeWidth={1.5} aria-hidden="true" />
                  <span>Idempotency-Key</span>
                </dt>
                <dd className="mt-1 break-all font-mono text-xs text-ink tabular-figures dark:text-night-ink">
                  {tx.idempotencyKey ?? '—'}
                </dd>
              </div>

              <div>
                <dt className="text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted">
                  Request ID
                </dt>
                <dd className="mt-1 break-all font-mono text-xs text-ink tabular-figures dark:text-night-ink">
                  {tx.requestId ?? '—'}
                </dd>
              </div>

              <div>
                <dt className="flex items-center gap-1 text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted">
                  <Clock className="h-3 w-3" strokeWidth={1.5} aria-hidden="true" />
                  <span>Committed at</span>
                </dt>
                <dd className="mt-1 font-mono text-xs text-ink tabular-figures dark:text-night-ink">
                  {formatTimestamp(tx.createdAt)}
                </dd>
              </div>

              {tx.description && (
                <div className="sm:col-span-2">
                  <dt className="text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted">
                    Description
                  </dt>
                  <dd className="mt-1 text-sm text-ink dark:text-night-ink">{tx.description}</dd>
                </div>
              )}

              {tx.reference && (
                <div className="sm:col-span-2">
                  <dt className="text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted">
                    Reference
                  </dt>
                  <dd className="mt-1 font-mono text-xs text-ink dark:text-night-ink">
                    {tx.reference}
                  </dd>
                </div>
              )}

              {tx.reversalOf && (
                <div className="sm:col-span-2 lg:col-span-4">
                  <dt className="text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:text-night-muted">
                    Reversal of original transaction
                  </dt>
                  <dd className="mt-1 font-mono text-xs">
                    <Link
                      to={`/app/transactions/${encodeURIComponent(tx.reversalOf)}`}
                      className="text-brass-ink hover:underline dark:text-brass-dark"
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

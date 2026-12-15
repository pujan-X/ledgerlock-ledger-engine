import { useQuery } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, RefreshCw } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { apiClient, type LedgerEntryResponse } from '../../api/client';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Badge } from '../../components/ui/Badge';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Select } from '../../components/ui/Select';
import { Skeleton } from '../../components/ui/Skeleton';
import { Tooltip } from '../../components/ui/Tooltip';
import { formatTimestamp } from '../../lib/date';
import { formatCurrencyDisplay, formatPlainDecimal } from '../../lib/money';
import { splitOwnedAndSystemAccounts, useAccountsQuery } from '../accounts/useAccountsQuery';
import { useAuth } from '../auth/authContextValue';
import { useQuickTour } from '../dashboard/quickTourStorage';

const PAGE_SIZES = [20, 50, 100] as const;

function entryDescriptionLabel(entry: LedgerEntryResponse): string {
  const shortTx = (entry.transactionId ?? '').slice(0, 8);
  const directionLabel = entry.direction === 'DEBIT' ? 'Money out (Debit)' : 'Money in (Credit)';
  return shortTx ? `${directionLabel} · Tx ${shortTx}` : directionLabel;
}

export function StatementsPage() {
  const { user, isAdmin } = useAuth();
  const [searchParams, setSearchParams] = useSearchParams();
  const requestedAccountId = searchParams.get('accountId') ?? '';

  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState<number>(20);

  const accountsQuery = useAccountsQuery();
  const allAccounts = accountsQuery.data?.content ?? [];
  const { ownedWallets, otherAccounts } = splitOwnedAndSystemAccounts(allAccounts, user?.id);
  const selectableAccounts = isAdmin ? [...ownedWallets, ...otherAccounts] : ownedWallets;

  const { markViewedStatement } = useQuickTour(user?.id, ownedWallets);

  useEffect(() => {
    markViewedStatement();
  }, [markViewedStatement]);

  const activeAccount =
    selectableAccounts.find((a) => a.id === requestedAccountId) ?? selectableAccounts[0];
  const activeAccountId = activeAccount?.id ?? '';

  useEffect(() => {
    if (activeAccountId && activeAccountId !== requestedAccountId) {
      setSearchParams({ accountId: activeAccountId }, { replace: true });
    }
  }, [activeAccountId, requestedAccountId, setSearchParams]);

  const entriesQuery = useQuery({
    queryKey: ['account-entries', activeAccountId, page, pageSize],
    queryFn: () =>
      apiClient.getAccountEntries(activeAccountId, {
        page,
        size: pageSize,
      }),
    enabled: Boolean(activeAccountId),
  });

  const entries = entriesQuery.data?.content ?? [];
  const totalPages = entriesQuery.data?.totalPages ?? 0;
  const totalElements = entriesQuery.data?.totalElements ?? 0;
  const isLastPage = entriesQuery.data?.last ?? page + 1 >= totalPages;

  const handleWalletChange = (nextId: string) => {
    setPage(0);
    setSearchParams({ accountId: nextId });
  };

  const accountsError = accountsQuery.error instanceof LedgerApiError ? accountsQuery.error : null;
  const entriesError = entriesQuery.error instanceof LedgerApiError ? entriesQuery.error : null;

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-4 py-8 sm:px-6">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-paper-border pb-4 dark:border-charcoal-border">
        <div>
          <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
            Account statement
          </p>
          <h1 className="mt-1 text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
            Ledger statement
          </h1>
          <p className="mt-1 text-sm text-paper-muted dark:text-charcoal-muted">
            Chronological history of posted debits and credits, newest entries first.
          </p>
        </div>

        <Link
          to="/app"
          className="inline-flex min-h-[44px] items-center rounded-md border border-paper-border bg-white px-4 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
        >
          Back to dashboard
        </Link>
      </div>

      {accountsQuery.isLoading ? (
        <Card className="space-y-3">
          <Skeleton className="h-10 w-72" />
          <Skeleton className="h-40 w-full" />
        </Card>
      ) : accountsQuery.isError ? (
        <Card className="space-y-3">
          <ApiErrorAlert
            error={
              accountsError ??
              new LedgerApiError({
                status: 0,
                code: 'INTERNAL_ERROR',
                title: 'Error',
                detail: 'Could not load accounts.',
                friendlyMessage: 'Could not load your wallets right now.',
              })
            }
          />
          <Button
            variant="secondary"
            size="sm"
            onClick={() => void accountsQuery.refetch()}
            leftIcon={<RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
          >
            Retry
          </Button>
        </Card>
      ) : selectableAccounts.length === 0 ? (
        <Card className="space-y-4">
          <p className="text-sm text-paper-ink dark:text-charcoal-ink">
            You do not have any wallets yet. Create a wallet first to view statement entries.
          </p>
          <Link
            to="/app"
            className="inline-flex min-h-[44px] items-center justify-center rounded-md bg-ledger px-4 text-sm font-medium text-white hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
          >
            Go to dashboard
          </Link>
        </Card>
      ) : (
        <>
          {/* Wallet selector & summary */}
          <Card className="grid gap-4 sm:grid-cols-12 sm:items-end">
            <div className="sm:col-span-6">
              <Select
                label="Wallet"
                value={activeAccountId}
                onChange={(e) => {
                  handleWalletChange(e.target.value);
                }}
              >
                {selectableAccounts.map((acc) => (
                  <option key={acc.id} value={acc.id}>
                    {acc.name} ({acc.currency})
                    {acc.type !== 'CUSTOMER_WALLET' ? ` · ${acc.type ?? ''}` : ''}
                  </option>
                ))}
              </Select>
            </div>

            <div className="sm:col-span-3">
              <Select
                label="Rows per page"
                value={String(pageSize)}
                onChange={(e) => {
                  setPageSize(Number.parseInt(e.target.value, 10));
                  setPage(0);
                }}
              >
                {PAGE_SIZES.map((size) => (
                  <option key={size} value={size}>
                    {size} per page
                  </option>
                ))}
              </Select>
            </div>

            {activeAccount && (
              <div className="rounded-md border border-paper-hairline bg-paper px-3.5 py-2.5 sm:col-span-3 dark:border-charcoal-border dark:bg-charcoal">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-[11px] font-medium uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
                    Current balance
                  </span>
                  <Badge tone="neutral">{activeAccount.currency}</Badge>
                </div>
                <p className="mt-0.5 font-mono text-lg font-semibold text-paper-ink tabular-figures dark:text-charcoal-ink">
                  {formatCurrencyDisplay(activeAccount.balance, activeAccount.currency ?? 'USD')}
                </p>
              </div>
            )}
          </Card>

          {/* Statement table */}
          <Card className="overflow-hidden p-0 sm:p-0">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-paper-border px-5 py-3 dark:border-charcoal-border">
              <div className="flex items-center gap-1.5">
                <h2 className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
                  Entries ({activeAccount?.currency ?? 'USD'})
                </h2>
                <Tooltip
                  label="Running balance"
                  explanation="Balance shown on every line is the exact balance_after stored when that immutable entry was posted."
                />
              </div>
              <span className="font-mono text-xs text-paper-muted tabular-figures dark:text-charcoal-muted">
                {totalElements} total {totalElements === 1 ? 'entry' : 'entries'}
              </span>
            </div>

            {entriesQuery.isLoading ? (
              <div className="space-y-3 p-5">
                <Skeleton className="h-9 w-full" />
                <Skeleton className="h-9 w-full" />
                <Skeleton className="h-9 w-full" />
              </div>
            ) : entriesQuery.isError ? (
              <div className="space-y-3 p-5">
                <ApiErrorAlert
                  error={
                    entriesError ??
                    new LedgerApiError({
                      status: 0,
                      code: 'INTERNAL_ERROR',
                      title: 'Error',
                      detail: 'Could not load statement entries.',
                      friendlyMessage: 'Could not load entries for this wallet.',
                    })
                  }
                />
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() => void entriesQuery.refetch()}
                  leftIcon={<RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
                >
                  Retry
                </Button>
              </div>
            ) : entries.length === 0 ? (
              <div className="space-y-3 p-6 text-sm text-paper-muted dark:text-charcoal-muted">
                <p>No ledger entries have been posted for this wallet yet.</p>
                <div className="flex flex-wrap gap-2">
                  <Link
                    to={`/app/deposit?accountId=${encodeURIComponent(activeAccountId)}`}
                    className="inline-flex min-h-[40px] items-center rounded-md bg-ledger px-3.5 text-xs font-medium text-white hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
                  >
                    Add test money
                  </Link>
                </div>
              </div>
            ) : (
              <>
                <div className="overflow-x-auto">
                  <table className="w-full border-collapse text-left text-sm">
                    <thead>
                      <tr className="border-b border-paper-border text-xs font-medium uppercase tracking-wider text-paper-muted dark:border-charcoal-border dark:text-charcoal-muted">
                        <th className="px-5 py-2.5">Date</th>
                        <th className="px-5 py-2.5">Description</th>
                        <th className="px-5 py-2.5 text-right">Money out</th>
                        <th className="px-5 py-2.5 text-right">Money in</th>
                        <th className="px-5 py-2.5 text-right">Balance</th>
                        <th className="px-5 py-2.5 text-right">Receipt</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-paper-hairline dark:divide-charcoal-border">
                      {entries.map((entry) => {
                        const isDebit = entry.direction === 'DEBIT';
                        const isCredit = entry.direction === 'CREDIT';
                        const txId = entry.transactionId ?? '';
                        return (
                          <tr key={entry.id ?? `${txId}-${entry.direction ?? ''}`}>
                            <td className="whitespace-nowrap px-5 py-3 font-mono text-xs text-paper-muted tabular-figures dark:text-charcoal-muted">
                              {formatTimestamp(entry.createdAt)}
                            </td>
                            <td className="px-5 py-3 text-paper-ink dark:text-charcoal-ink">
                              {entryDescriptionLabel(entry)}
                            </td>
                            <td className="whitespace-nowrap px-5 py-3 text-right font-mono text-red-700 tabular-figures dark:text-red-400">
                              {isDebit ? formatPlainDecimal(entry.amount) : '—'}
                            </td>
                            <td className="whitespace-nowrap px-5 py-3 text-right font-mono text-ledger tabular-figures dark:text-emerald-400">
                              {isCredit ? formatPlainDecimal(entry.amount) : '—'}
                            </td>
                            <td className="whitespace-nowrap px-5 py-3 text-right font-mono font-medium text-paper-ink tabular-figures dark:text-charcoal-ink">
                              {formatPlainDecimal(entry.balanceAfter)}
                            </td>
                            <td className="whitespace-nowrap px-5 py-3 text-right">
                              {txId ? (
                                <Link
                                  to={`/app/transactions/${encodeURIComponent(txId)}`}
                                  className="inline-flex min-h-[36px] items-center rounded-md px-2 text-xs font-medium text-ledger hover:underline dark:text-emerald-400"
                                >
                                  View entry
                                </Link>
                              ) : (
                                '—'
                              )}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>

                {/* Pagination footer */}
                <div className="flex flex-wrap items-center justify-between gap-3 border-t border-paper-border px-5 py-3 text-xs dark:border-charcoal-border">
                  <span className="font-mono text-paper-muted tabular-figures dark:text-charcoal-muted">
                    Page {page + 1} of {Math.max(totalPages, 1)}
                  </span>
                  <div className="flex items-center gap-2">
                    <Button
                      variant="secondary"
                      size="sm"
                      disabled={page === 0 || entriesQuery.isFetching}
                      onClick={() => {
                        setPage((p) => Math.max(0, p - 1));
                      }}
                      leftIcon={<ChevronLeft className="h-3.5 w-3.5" aria-hidden="true" />}
                    >
                      Previous
                    </Button>
                    <Button
                      variant="secondary"
                      size="sm"
                      disabled={isLastPage || entriesQuery.isFetching}
                      onClick={() => {
                        setPage((p) => p + 1);
                      }}
                    >
                      <span>Next</span>
                      <ChevronRight className="h-3.5 w-3.5" aria-hidden="true" />
                    </Button>
                  </div>
                </div>
              </>
            )}
          </Card>
        </>
      )}
    </div>
  );
}

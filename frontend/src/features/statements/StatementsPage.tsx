import { useQuery } from '@tanstack/react-query';
import { ChevronDown, ChevronLeft, ChevronRight, RefreshCw } from 'lucide-react';
import { Fragment, useEffect, useMemo, useState } from 'react';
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
import {
  formatMonthHeading,
  formatShortDate,
  formatTimestamp,
  getMonthGroupKey,
} from '../../lib/date';
import { shortAccountId } from '../../lib/formatId';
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

interface MonthGroup {
  monthKey: string;
  heading: string;
  entries: LedgerEntryResponse[];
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

  const entries = useMemo(() => entriesQuery.data?.content ?? [], [entriesQuery.data?.content]);

  const monthGroups = useMemo<MonthGroup[]>(() => {
    const groups: MonthGroup[] = [];
    for (const entry of entries) {
      const monthKey = getMonthGroupKey(entry.createdAt);
      const lastGroup = groups[groups.length - 1];
      if (lastGroup && lastGroup.monthKey === monthKey) {
        lastGroup.entries.push(entry);
      } else {
        groups.push({
          monthKey,
          heading: formatMonthHeading(monthKey),
          entries: [entry],
        });
      }
    }
    return groups;
  }, [entries]);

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
    <div className="mx-auto max-w-6xl space-y-6 px-4 py-6 sm:px-6 sm:py-8">
      {/* Header */}
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-paper-border pb-5 dark:border-night-border">
        <div>
          <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
            Account ledger
          </p>
          <h1 className="mt-1 font-serif text-2xl font-semibold tracking-tight text-ink sm:text-3xl dark:text-night-ink">
            Ledger statement
          </h1>
          <p className="mt-1 text-sm text-ink-muted dark:text-night-muted">
            Chronological history of posted debits and credits, newest entries first.
          </p>
        </div>

        <Link
          to="/app"
          className="inline-flex min-h-[44px] items-center rounded-lg border border-paper-border bg-paper-card px-4 text-sm font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
        >
          Back to dashboard
        </Link>
      </div>

      {accountsQuery.isLoading ? (
        <Card className="space-y-3">
          <Skeleton className="h-10 w-72" />
          <Skeleton className="h-44 w-full" />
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
            leftIcon={<RefreshCw className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />}
          >
            Retry
          </Button>
        </Card>
      ) : selectableAccounts.length === 0 ? (
        <Card className="space-y-4">
          <p className="text-sm text-ink dark:text-night-ink">
            You do not have any wallets yet. Create a wallet first to view statement entries.
          </p>
          <Link
            to="/app"
            className="inline-flex min-h-[44px] items-center justify-center rounded-lg bg-ink px-4 text-sm font-medium text-white hover:bg-ink-hover dark:bg-night-ink dark:text-ink dark:hover:bg-white"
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
                    {acc.name} #{shortAccountId(acc.id)} ({acc.currency})
                    {acc.type !== 'CUSTOMER_WALLET' ? ` · ${acc.type ?? ''}` : ''}
                  </option>
                ))}
              </Select>
            </div>

            <div className="sm:col-span-2">
              <Select
                label="Rows"
                value={String(pageSize)}
                onChange={(e) => {
                  setPageSize(Number.parseInt(e.target.value, 10));
                  setPage(0);
                }}
              >
                {PAGE_SIZES.map((size) => (
                  <option key={size} value={size}>
                    {size} / page
                  </option>
                ))}
              </Select>
            </div>

            {activeAccount && (
              <div className="rounded-lg border border-paper-hairline bg-paper px-4 py-2.5 sm:col-span-4 dark:border-night-border dark:bg-night">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
                    Current balance
                  </span>
                  <Badge tone="neutral">{activeAccount.currency}</Badge>
                </div>
                <p className="mt-1 font-serif text-2xl font-semibold text-ink tabular-figures dark:text-night-ink">
                  {formatCurrencyDisplay(activeAccount.balance, activeAccount.currency ?? 'USD')}
                </p>
              </div>
            )}
          </Card>

          {/* Statement table */}
          <Card className="overflow-hidden p-0 sm:p-0">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-paper-border px-5 py-3.5 dark:border-night-border">
              <div className="flex items-center gap-1">
                <h2 className="text-sm font-semibold text-ink dark:text-night-ink">
                  Entries ({activeAccount?.currency ?? 'USD'})
                </h2>
                <Tooltip
                  label="Running balance"
                  explanation="Balance shown on every line is the exact balance_after recorded when that immutable ledger entry was posted."
                />
              </div>
              <span className="font-mono text-xs text-ink-muted tabular-figures dark:text-night-muted">
                {totalElements} total {totalElements === 1 ? 'entry' : 'entries'}
              </span>
            </div>

            {entriesQuery.isLoading ? (
              <div className="space-y-3 p-5">
                <Skeleton className="h-10 w-full" />
                <Skeleton className="h-10 w-full" />
                <Skeleton className="h-10 w-full" />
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
                  leftIcon={
                    <RefreshCw className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />
                  }
                >
                  Retry
                </Button>
              </div>
            ) : entries.length === 0 ? (
              <div className="space-y-3 p-6 text-sm text-ink-muted dark:text-night-muted">
                <p>No ledger entries have been posted for this wallet yet.</p>
                <div className="flex flex-wrap gap-2">
                  <Link
                    to={`/app/deposit?accountId=${encodeURIComponent(activeAccountId)}`}
                    className="inline-flex min-h-[44px] items-center rounded-lg bg-ink px-4 text-xs font-medium text-white hover:bg-ink-hover dark:bg-night-ink dark:text-ink dark:hover:bg-white"
                  >
                    Add test money
                  </Link>
                </div>
              </div>
            ) : (
              <>
                {/* Desktop & Tablet ledger table (>= 640px) */}
                <div className="hidden max-h-[600px] overflow-auto sm:block">
                  <table className="w-full border-collapse text-left text-sm">
                    <thead className="sticky top-0 z-10 bg-paper-card shadow-[0_1px_0_0_#DED8CB] dark:bg-night-surface dark:shadow-[0_1px_0_0_#2B313C]">
                      <tr className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
                        <th className="px-5 py-3">Date</th>
                        <th className="px-5 py-3">Description</th>
                        <th className="px-5 py-3 text-right">Money out</th>
                        <th className="px-5 py-3 text-right">Money in</th>
                        <th className="px-5 py-3 text-right">Balance</th>
                        <th className="px-5 py-3 text-right">Receipt</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-paper-hairline dark:divide-night-border">
                      {monthGroups.map((group) => (
                        <Fragment key={group.monthKey}>
                          <tr className="bg-paper-subtle/70 dark:bg-night-elevated/70">
                            <th
                              colSpan={6}
                              scope="colgroup"
                              className="px-5 py-2 text-[11px] font-semibold uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted"
                            >
                              {group.heading}
                            </th>
                          </tr>
                          {group.entries.map((entry) => {
                            const isDebit = entry.direction === 'DEBIT';
                            const isCredit = entry.direction === 'CREDIT';
                            const txId = entry.transactionId ?? '';
                            return (
                              <tr
                                key={entry.id ?? `${txId}-${entry.direction ?? ''}`}
                                className="transition-colors duration-150 hover:bg-paper/70 dark:hover:bg-night/60"
                              >
                                <td className="whitespace-nowrap px-5 py-3 font-mono text-xs text-ink-muted tabular-figures dark:text-night-muted">
                                  {formatTimestamp(entry.createdAt)}
                                </td>
                                <td className="px-5 py-3 text-ink dark:text-night-ink">
                                  {entryDescriptionLabel(entry)}
                                </td>
                                <td className="whitespace-nowrap px-5 py-3 text-right font-mono text-danger tabular-figures dark:text-red-400">
                                  {isDebit ? formatPlainDecimal(entry.amount) : '—'}
                                </td>
                                <td className="whitespace-nowrap px-5 py-3 text-right font-mono text-ink tabular-figures dark:text-night-ink">
                                  {isCredit ? formatPlainDecimal(entry.amount) : '—'}
                                </td>
                                <td className="whitespace-nowrap px-5 py-3 text-right font-mono font-semibold text-ink tabular-figures dark:text-night-ink">
                                  {formatPlainDecimal(entry.balanceAfter)}
                                </td>
                                <td className="whitespace-nowrap px-5 py-3 text-right">
                                  {txId ? (
                                    <Link
                                      to={`/app/transactions/${encodeURIComponent(txId)}`}
                                      className="inline-flex min-h-[44px] items-center rounded-lg px-2 text-xs font-medium text-brass-ink hover:underline dark:text-brass-dark"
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
                        </Fragment>
                      ))}
                    </tbody>
                  </table>
                </div>

                {/* Stacked row cards below 640px */}
                <div className="divide-y divide-paper-hairline sm:hidden dark:divide-night-border">
                  {monthGroups.map((group) => (
                    <div key={group.monthKey}>
                      <div className="border-b border-paper-hairline bg-paper-subtle/70 px-4 py-2 text-[11px] font-semibold uppercase tracking-[0.08em] text-ink-muted dark:border-night-border dark:bg-night-elevated/70 dark:text-night-muted">
                        {group.heading}
                      </div>
                      <div className="divide-y divide-paper-hairline dark:divide-night-border">
                        {group.entries.map((entry) => {
                          const isDebit = entry.direction === 'DEBIT';
                          const txId = entry.transactionId ?? '';
                          return (
                            <div
                              key={entry.id ?? `${txId}-${entry.direction ?? ''}`}
                              className="px-4 py-3"
                            >
                              <div className="flex items-start justify-between gap-3">
                                <div className="min-w-0">
                                  <p className="text-sm font-medium text-ink dark:text-night-ink">
                                    {entryDescriptionLabel(entry)}
                                  </p>
                                  <p className="mt-0.5 font-mono text-[11px] text-ink-muted tabular-figures dark:text-night-muted">
                                    {formatShortDate(entry.createdAt)} UTC
                                  </p>
                                </div>
                                <span
                                  className={`shrink-0 font-mono text-sm font-semibold tabular-figures ${
                                    isDebit
                                      ? 'text-danger dark:text-red-400'
                                      : 'text-ink dark:text-night-ink'
                                  }`}
                                >
                                  {isDebit ? '-' : '+'}
                                  {formatPlainDecimal(entry.amount)}
                                </span>
                              </div>

                              <details className="mt-2">
                                <summary className="inline-flex min-h-[36px] cursor-pointer items-center gap-1 text-xs font-medium text-brass-ink dark:text-brass-dark">
                                  <span>Details</span>
                                  <ChevronDown
                                    className="h-3.5 w-3.5"
                                    strokeWidth={1.5}
                                    aria-hidden="true"
                                  />
                                </summary>
                                <div className="mt-2 space-y-2 rounded-lg border border-paper-hairline bg-paper p-3 text-xs dark:border-night-border dark:bg-night">
                                  <div className="flex justify-between gap-2">
                                    <span className="text-ink-muted dark:text-night-muted">
                                      Running balance
                                    </span>
                                    <span className="font-mono font-semibold text-ink tabular-figures dark:text-night-ink">
                                      {formatPlainDecimal(entry.balanceAfter)}
                                    </span>
                                  </div>
                                  {txId && (
                                    <div className="flex items-center justify-between gap-2 pt-1">
                                      <span className="truncate font-mono text-[11px] text-ink-muted dark:text-night-muted">
                                        {txId}
                                      </span>
                                      <Link
                                        to={`/app/transactions/${encodeURIComponent(txId)}`}
                                        className="inline-flex min-h-[44px] shrink-0 items-center font-medium text-brass-ink hover:underline dark:text-brass-dark"
                                      >
                                        View entry
                                      </Link>
                                    </div>
                                  )}
                                </div>
                              </details>
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  ))}
                </div>

                {/* Pagination footer */}
                <div className="flex flex-wrap items-center justify-between gap-3 border-t border-paper-border px-5 py-3 text-xs dark:border-night-border">
                  <span className="font-mono text-ink-muted tabular-figures dark:text-night-muted">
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
                      leftIcon={
                        <ChevronLeft className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />
                      }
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
                      <ChevronRight className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />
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

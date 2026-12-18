import { ArrowLeftRight, ChevronDown, Plus, PlusCircle, RefreshCw } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Badge } from '../../components/ui/Badge';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Skeleton } from '../../components/ui/Skeleton';
import { Tooltip } from '../../components/ui/Tooltip';
import { shortAccountId } from '../../lib/formatId';
import { formatCurrencyDisplay } from '../../lib/money';
import { CreateWalletModal } from '../accounts/CreateWalletModal';
import { WalletCard } from '../accounts/WalletCard';
import {
  computeCurrencyTotals,
  splitOwnedAndSystemAccounts,
  useAccountsQuery,
} from '../accounts/useAccountsQuery';
import { useAuth } from '../auth/authContextValue';
import { EmptyWalletsIllustration } from './EmptyWalletsIllustration';
import { QuickTourCard } from './QuickTourCard';
import { useQuickTour } from './quickTourStorage';

interface DashboardPageProps {
  mode?: 'dashboard' | 'wallets';
}

export function DashboardPage({ mode = 'dashboard' }: DashboardPageProps) {
  const { user, isAdmin } = useAuth();
  const [createOpen, setCreateOpen] = useState(false);

  const accountsQuery = useAccountsQuery();
  const accounts = accountsQuery.data?.content ?? [];
  const { ownedWallets, otherAccounts } = splitOwnedAndSystemAccounts(accounts, user?.id);
  const currencyTotals = computeCurrencyTotals(ownedWallets);
  const quickTour = useQuickTour(user?.id, ownedWallets);

  const queryError = accountsQuery.error instanceof LedgerApiError ? accountsQuery.error : null;

  return (
    <div className="mx-auto max-w-6xl space-y-6 px-4 py-6 sm:px-6 sm:py-8">
      {/* Editorial Hero Header & Actions */}
      <div className="flex flex-col justify-between gap-4 border-b border-paper-border pb-5 sm:flex-row sm:items-end dark:border-night-border">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
              {mode === 'wallets' ? 'Wallet accounts' : 'Ledger overview'}
            </p>
            <Badge tone={isAdmin ? 'brass' : 'neutral'}>
              {isAdmin ? 'ADMIN ROLE' : 'CUSTOMER ROLE'}
            </Badge>
          </div>
          <h1 className="mt-1 font-serif text-2xl font-semibold tracking-tight text-ink sm:text-3xl dark:text-night-ink">
            Hello, {user?.fullName}
          </h1>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <Button
            variant="secondary"
            size="sm"
            onClick={() => {
              setCreateOpen(true);
            }}
            leftIcon={<Plus className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />}
          >
            Create wallet
          </Button>
          <Link
            to="/app/deposit"
            className="inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-lg border border-paper-border bg-paper-card px-3.5 text-sm font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
          >
            <PlusCircle
              className="h-4 w-4 text-brass-ink dark:text-brass-dark"
              strokeWidth={1.5}
              aria-hidden="true"
            />
            <span>Add test money</span>
          </Link>
          <Link
            to="/app/transfer"
            className="inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-lg bg-ink px-4 text-sm font-medium text-white transition-colors duration-150 hover:bg-ink-hover dark:bg-night-ink dark:text-ink dark:hover:bg-white"
          >
            <ArrowLeftRight className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
            <span>Send money</span>
          </Link>
        </div>
      </div>

      {/* Hero Total Balance Strip */}
      <section aria-labelledby="totals-heading" className="space-y-3">
        <div className="flex items-center gap-1">
          <h2
            id="totals-heading"
            className="text-xs font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted"
          >
            Total balance
          </h2>
          <Tooltip
            label="Balance computation"
            explanation="Each wallet balance equals SUM(CREDIT) - SUM(DEBIT). Totals sum per-currency wallets with 4-decimal BigInt precision and never round using JavaScript floats."
          />
        </div>

        {accountsQuery.isLoading ? (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <Skeleton className="h-28" />
            <Skeleton className="h-28" />
          </div>
        ) : accountsQuery.isError ? (
          <Card className="space-y-3">
            <ApiErrorAlert
              error={
                queryError ??
                new LedgerApiError({
                  status: 0,
                  code: 'INTERNAL_ERROR',
                  title: 'Error',
                  detail: 'Failed to load accounts.',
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
        ) : currencyTotals.length > 0 ? (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {currencyTotals.map((total) => (
              <Card key={total.currency} className="space-y-1.5">
                <div className="flex items-center justify-between">
                  <span className="font-mono text-xs font-semibold uppercase tracking-[0.08em] text-brass-ink dark:text-brass-dark">
                    {total.currency}
                  </span>
                  <span className="font-mono text-[11px] text-ink-muted dark:text-night-muted">
                    {total.walletCount} {total.walletCount === 1 ? 'wallet' : 'wallets'}
                  </span>
                </div>
                <p className="font-serif text-3xl font-semibold tracking-tight text-ink tabular-figures sm:text-4xl dark:text-night-ink">
                  {formatCurrencyDisplay(total.totalFormattedDecimal, total.currency)}
                </p>
              </Card>
            ))}
          </div>
        ) : (
          <Card className="flex flex-col items-start justify-between gap-6 sm:flex-row sm:items-center">
            <div className="flex flex-col items-start gap-4 sm:flex-row sm:items-center">
              <EmptyWalletsIllustration />
              <div>
                <h3 className="font-serif text-lg font-semibold text-ink dark:text-night-ink">
                  No wallets opened yet
                </h3>
                <p className="mt-1 max-w-md text-sm text-ink-muted dark:text-night-muted">
                  Create your first USD, EUR, INR, or GBP wallet to add fake test funds and watch
                  every transaction write balanced debit and credit entries.
                </p>
              </div>
            </div>
            <Button
              onClick={() => {
                setCreateOpen(true);
              }}
              leftIcon={<Plus className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />}
              className="shrink-0"
            >
              Create wallet
            </Button>
          </Card>
        )}
      </section>

      {/* Quick tour */}
      {mode === 'dashboard' && (
        <>
          <QuickTourCard state={quickTour.state} onDismiss={quickTour.dismiss} />
          {quickTour.state.dismissed && (
            <div className="flex justify-end">
              <button
                type="button"
                onClick={quickTour.restore}
                className="inline-flex min-h-[44px] items-center px-2 text-xs font-medium text-brass-ink hover:underline dark:text-brass-dark"
              >
                Show quick tour
              </button>
            </div>
          )}
        </>
      )}

      {/* Personal Wallets Grid */}
      {(accountsQuery.isLoading || ownedWallets.length > 0) && (
        <section aria-labelledby="wallets-heading" className="space-y-3">
          <div className="flex items-center justify-between gap-2">
            <h2
              id="wallets-heading"
              className="text-xs font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted"
            >
              Personal wallets
            </h2>
            <span className="font-mono text-xs text-ink-muted tabular-figures dark:text-night-muted">
              {ownedWallets.length} {ownedWallets.length === 1 ? 'account' : 'accounts'}
            </span>
          </div>

          {accountsQuery.isLoading ? (
            <div className="grid gap-4 md:grid-cols-2">
              <Skeleton className="h-56" />
              <Skeleton className="h-56" />
            </div>
          ) : (
            <div className="grid gap-4 md:grid-cols-2">
              {ownedWallets.map((account) => (
                <WalletCard
                  key={account.id ?? account.name}
                  account={account}
                  currentUserId={user?.id}
                />
              ))}
            </div>
          )}
        </section>
      )}

      {/* Admin-only collapsed System accounts section (never mixed with personal wallets) */}
      {isAdmin && otherAccounts.length > 0 && (
        <section aria-labelledby="system-accounts-heading">
          <details className="rounded-lg border border-paper-border bg-paper-card shadow-ledger dark:border-night-border dark:bg-night-surface">
            <summary
              id="system-accounts-heading"
              className="flex min-h-[48px] cursor-pointer items-center justify-between gap-3 px-5 py-3 text-sm font-medium text-ink dark:text-night-ink"
            >
              <span className="flex items-center gap-2">
                <span>System accounts</span>
                <Badge tone="neutral">{otherAccounts.length}</Badge>
              </span>
              <span className="inline-flex items-center gap-1 text-xs text-ink-muted dark:text-night-muted">
                <span>Settlement &amp; counterparty ledgers</span>
                <ChevronDown className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
              </span>
            </summary>

            <div className="border-t border-paper-hairline dark:border-night-border">
              {/* Desktop/Tablet table */}
              <div className="hidden overflow-x-auto sm:block">
                <table className="w-full border-collapse text-left text-xs">
                  <thead>
                    <tr className="border-b border-paper-border bg-paper text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:border-night-border dark:bg-night dark:text-night-muted">
                      <th className="px-5 py-2.5">Account</th>
                      <th className="px-5 py-2.5">Type</th>
                      <th className="px-5 py-2.5">Currency</th>
                      <th className="px-5 py-2.5 text-right">Balance</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-paper-hairline dark:divide-night-border">
                    {otherAccounts.map((acc) => (
                      <tr key={acc.id}>
                        <td className="px-5 py-2.5 font-medium text-ink dark:text-night-ink">
                          {acc.name}{' '}
                          <span className="font-mono text-[11px] text-ink-muted dark:text-night-muted">
                            #{shortAccountId(acc.id)}
                          </span>
                        </td>
                        <td className="px-5 py-2.5 font-mono text-ink-muted dark:text-night-muted">
                          {acc.type}
                        </td>
                        <td className="px-5 py-2.5 font-mono text-ink-muted dark:text-night-muted">
                          {acc.currency}
                        </td>
                        <td className="px-5 py-2.5 text-right font-mono text-ink tabular-figures dark:text-night-ink">
                          {formatCurrencyDisplay(acc.balance, acc.currency ?? 'USD')}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              {/* Mobile row cards (< 640px) */}
              <div className="divide-y divide-paper-hairline sm:hidden dark:divide-night-border">
                {otherAccounts.map((acc) => (
                  <div key={acc.id} className="space-y-1 px-4 py-3 text-xs">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-medium text-ink dark:text-night-ink">
                        {acc.name} · #{shortAccountId(acc.id)}
                      </span>
                      <span className="font-mono font-semibold text-ink tabular-figures dark:text-night-ink">
                        {formatCurrencyDisplay(acc.balance, acc.currency ?? 'USD')}
                      </span>
                    </div>
                    <p className="font-mono text-[11px] text-ink-muted dark:text-night-muted">
                      {acc.type} · {acc.currency}
                    </p>
                  </div>
                ))}
              </div>
            </div>
          </details>
        </section>
      )}

      <CreateWalletModal
        open={createOpen}
        onClose={() => {
          setCreateOpen(false);
        }}
      />
    </div>
  );
}

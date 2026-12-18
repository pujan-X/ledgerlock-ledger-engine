import { ArrowLeftRight, Plus, PlusCircle, RefreshCw } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Badge } from '../../components/ui/Badge';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Skeleton } from '../../components/ui/Skeleton';
import { Tooltip } from '../../components/ui/Tooltip';
import { LedgerApiError } from '../../api/errors';
import { formatCurrencyDisplay } from '../../lib/money';
import { CreateWalletModal } from '../accounts/CreateWalletModal';
import { WalletCard } from '../accounts/WalletCard';
import {
  computeCurrencyTotals,
  splitOwnedAndSystemAccounts,
  useAccountsQuery,
} from '../accounts/useAccountsQuery';
import { useAuth } from '../auth/authContextValue';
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
    <div className="mx-auto max-w-5xl space-y-6 px-4 py-8 sm:px-6">
      {/* Header */}
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-paper-border pb-4 dark:border-charcoal-border">
        <div>
          <div className="flex items-center gap-2">
            <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
              {mode === 'wallets' ? 'Wallets' : 'Dashboard'}
            </p>
            <Badge tone={isAdmin ? 'balanced' : 'neutral'}>
              {isAdmin ? 'ADMIN ROLE' : 'CUSTOMER ROLE'}
            </Badge>
          </div>
          <h1 className="mt-1 text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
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
            leftIcon={<Plus className="h-4 w-4" aria-hidden="true" />}
          >
            Create wallet
          </Button>
          <Link
            to="/app/deposit"
            className="inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-md border border-paper-border bg-white px-3.5 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
          >
            <PlusCircle
              className="h-4 w-4 text-ledger dark:text-ledger-darkAccent"
              aria-hidden="true"
            />
            <span>Add test money</span>
          </Link>
          <Link
            to="/app/transfer"
            className="inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-md bg-ledger px-4 text-sm font-medium text-white transition-colors hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
          >
            <ArrowLeftRight className="h-4 w-4" aria-hidden="true" />
            <span>Send money</span>
          </Link>
        </div>
      </div>

      {/* Quick tour */}
      {mode === 'dashboard' && (
        <>
          <QuickTourCard state={quickTour.state} onDismiss={quickTour.dismiss} />
          {quickTour.state.dismissed && (
            <div className="flex justify-end">
              <button
                type="button"
                onClick={quickTour.restore}
                className="inline-flex min-h-[44px] items-center px-2 text-xs font-medium text-ledger hover:underline dark:text-emerald-400"
              >
                Show quick tour
              </button>
            </div>
          )}
        </>
      )}

      {/* Error banner */}
      {accountsQuery.isError && (
        <div className="space-y-3">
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
            leftIcon={<RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
          >
            Retry
          </Button>
        </div>
      )}

      {/* Total balance per currency */}
      <section aria-labelledby="totals-heading" className="space-y-3">
        <div className="flex items-center gap-1.5">
          <h2
            id="totals-heading"
            className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink"
          >
            Total balance by currency
          </h2>
          <Tooltip
            label="Balance computation"
            explanation="Each wallet stores a cached balance updated inside the same row lock, and totals are summed exactly without floating-point rounding."
          />
        </div>

        {accountsQuery.isLoading ? (
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <Skeleton className="h-24" />
            <Skeleton className="h-24" />
          </div>
        ) : currencyTotals.length > 0 ? (
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            {currencyTotals.map((total) => (
              <Card key={total.currency} className="p-4 sm:p-4">
                <p className="font-mono text-xs font-medium uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
                  {total.currency} · {total.walletCount}{' '}
                  {total.walletCount === 1 ? 'wallet' : 'wallets'}
                </p>
                <p className="mt-1.5 font-mono text-xl font-semibold text-paper-ink tabular-figures dark:text-charcoal-ink">
                  {formatCurrencyDisplay(total.totalFormattedDecimal, total.currency)}
                </p>
              </Card>
            ))}
          </div>
        ) : (
          <Card className="text-sm text-paper-muted dark:text-charcoal-muted">
            No wallets yet. Create your first wallet to start testing deposits and transfers.
          </Card>
        )}
      </section>

      {/* Wallets grid */}
      <section aria-labelledby="wallets-heading" className="space-y-3">
        <div className="flex items-center justify-between gap-2">
          <h2
            id="wallets-heading"
            className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink"
          >
            Your wallets
          </h2>
          <span className="font-mono text-xs text-paper-muted tabular-figures dark:text-charcoal-muted">
            {ownedWallets.length} {ownedWallets.length === 1 ? 'account' : 'accounts'}
          </span>
        </div>

        {accountsQuery.isLoading ? (
          <div className="grid gap-4 md:grid-cols-2">
            <Skeleton className="h-52" />
            <Skeleton className="h-52" />
          </div>
        ) : ownedWallets.length === 0 ? (
          <Card className="flex flex-col items-start justify-between gap-4 sm:flex-row sm:items-center">
            <div>
              <h3 className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
                Open your first test wallet
              </h3>
              <p className="mt-1 text-xs text-paper-muted dark:text-charcoal-muted">
                Choose USD, EUR, INR, or GBP. You can then add fake test money and transfer to
                another wallet or recipient.
              </p>
            </div>
            <Button
              onClick={() => {
                setCreateOpen(true);
              }}
              leftIcon={<Plus className="h-4 w-4" aria-hidden="true" />}
            >
              Create wallet
            </Button>
          </Card>
        ) : (
          <div className="grid gap-4 md:grid-cols-2">
            {ownedWallets.map((account) => (
              <WalletCard key={account.id ?? account.name} account={account} />
            ))}
          </div>
        )}
      </section>

      {/* Admin-only visibility into settlement / other accounts */}
      {isAdmin && otherAccounts.length > 0 && (
        <section aria-labelledby="system-accounts-heading" className="space-y-3">
          <h2
            id="system-accounts-heading"
            className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink"
          >
            All other &amp; system settlement accounts
          </h2>
          <Card className="overflow-hidden p-0 sm:p-0">
            <div className="overflow-x-auto">
              <table className="w-full border-collapse text-left text-xs">
                <thead>
                  <tr className="border-b border-paper-border font-medium uppercase tracking-wider text-paper-muted dark:border-charcoal-border dark:text-charcoal-muted">
                    <th className="px-4 py-2.5">Account</th>
                    <th className="px-4 py-2.5">Type</th>
                    <th className="px-4 py-2.5">Currency</th>
                    <th className="px-4 py-2.5 text-right">Balance</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-paper-hairline dark:divide-charcoal-border">
                  {otherAccounts.map((acc) => (
                    <tr key={acc.id}>
                      <td className="px-4 py-2.5 font-medium text-paper-ink dark:text-charcoal-ink">
                        {acc.name}
                      </td>
                      <td className="px-4 py-2.5 font-mono text-paper-muted dark:text-charcoal-muted">
                        {acc.type}
                      </td>
                      <td className="px-4 py-2.5 font-mono text-paper-muted dark:text-charcoal-muted">
                        {acc.currency}
                      </td>
                      <td className="px-4 py-2.5 text-right font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                        {formatCurrencyDisplay(acc.balance, acc.currency ?? 'USD')}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </Card>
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

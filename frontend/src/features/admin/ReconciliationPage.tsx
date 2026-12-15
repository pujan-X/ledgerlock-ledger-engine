import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, RefreshCw, ShieldCheck } from 'lucide-react';
import { useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { apiClient, type ReconciliationReportResponse } from '../../api/client';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Badge } from '../../components/ui/Badge';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Skeleton } from '../../components/ui/Skeleton';
import { Tooltip } from '../../components/ui/Tooltip';
import { useToast } from '../../components/ui/toastContext';
import { formatTimestamp } from '../../lib/date';
import { formatPlainDecimal, parseDecimalToScale4BigInt } from '../../lib/money';

function ReportSummaryCard({ report }: { report: ReconciliationReportResponse }) {
  const isOk = report.status === 'OK';
  const currencyEntries = Object.entries(report.currencyTotals ?? {}).sort(([a], [b]) =>
    a.localeCompare(b),
  );
  const discrepancies = report.discrepancies ?? [];

  return (
    <Card className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-paper-hairline pb-4 dark:border-charcoal-border">
        <div>
          <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
            Latest report
          </p>
          <div className="mt-1 flex flex-wrap items-center gap-2.5">
            <Badge tone={isOk ? 'balanced' : 'rose'}>{isOk ? 'OK' : 'DRIFT DETECTED'}</Badge>
            <span className="font-mono text-xs text-paper-muted tabular-figures dark:text-charcoal-muted">
              Last run: {formatTimestamp(report.createdAt)}
            </span>
          </div>
        </div>
        {report.triggeredBy && (
          <span className="font-mono text-xs text-paper-muted dark:text-charcoal-muted">
            Triggered by: {report.triggeredBy}
          </span>
        )}
      </div>

      {/* Metrics grid */}
      <dl className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <div className="rounded-md border border-paper-hairline bg-paper p-3 dark:border-charcoal-border dark:bg-charcoal">
          <dt className="text-xs text-paper-muted dark:text-charcoal-muted">Accounts checked</dt>
          <dd className="mt-1 font-mono text-lg font-semibold text-paper-ink tabular-figures dark:text-charcoal-ink">
            {report.accountsChecked ?? 0}
          </dd>
        </div>

        <div className="rounded-md border border-paper-hairline bg-paper p-3 dark:border-charcoal-border dark:bg-charcoal">
          <dt className="text-xs text-paper-muted dark:text-charcoal-muted">Mismatched accounts</dt>
          <dd
            className={`mt-1 font-mono text-lg font-semibold tabular-figures ${
              (report.mismatchedAccounts ?? 0) > 0
                ? 'text-red-700 dark:text-red-400'
                : 'text-ledger dark:text-emerald-400'
            }`}
          >
            {report.mismatchedAccounts ?? 0}
            {typeof report.totalDiscrepancyCount === 'number' &&
              report.totalDiscrepancyCount > (report.mismatchedAccounts ?? 0) && (
                <span className="ml-1.5 text-xs font-normal text-paper-muted dark:text-charcoal-muted">
                  ({report.totalDiscrepancyCount} total)
                </span>
              )}
          </dd>
        </div>

        <div className="rounded-md border border-paper-hairline bg-paper p-3 dark:border-charcoal-border dark:bg-charcoal">
          <dt className="text-xs text-paper-muted dark:text-charcoal-muted">
            Unbalanced transactions
          </dt>
          <dd
            className={`mt-1 font-mono text-lg font-semibold tabular-figures ${
              (report.unbalancedTransactions ?? 0) > 0
                ? 'text-red-700 dark:text-red-400'
                : 'text-ledger dark:text-emerald-400'
            }`}
          >
            {report.unbalancedTransactions ?? 0}
          </dd>
        </div>

        <div className="rounded-md border border-paper-hairline bg-paper p-3 dark:border-charcoal-border dark:bg-charcoal">
          <dt className="text-xs text-paper-muted dark:text-charcoal-muted">
            Global debits = credits
          </dt>
          <dd className="mt-1 font-mono text-sm font-semibold text-paper-ink tabular-figures dark:text-charcoal-ink">
            {report.globalBalanced ? 'Yes (balanced)' : 'No (mismatch)'}
          </dd>
        </div>
      </dl>

      {/* Global & per-currency totals */}
      <div className="space-y-2">
        <h3 className="text-xs font-semibold uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
          Per-currency net totals (must equal 0.0000)
        </h3>
        {currencyEntries.length === 0 ? (
          <p className="text-xs text-paper-muted dark:text-charcoal-muted">
            No currency balances recorded yet.
          </p>
        ) : (
          <div className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-4">
            {currencyEntries.map(([currency, rawSum]) => {
              const isZero = parseDecimalToScale4BigInt(rawSum) === 0n;
              return (
                <div
                  key={currency}
                  className="flex items-center justify-between rounded-md border border-paper-hairline bg-paper px-3 py-2 text-xs dark:border-charcoal-border dark:bg-charcoal"
                >
                  <span className="font-mono font-medium text-paper-ink dark:text-charcoal-ink">
                    {currency}
                  </span>
                  <span
                    className={`font-mono font-semibold tabular-figures ${
                      isZero
                        ? 'text-ledger dark:text-emerald-400'
                        : 'text-red-700 dark:text-red-400'
                    }`}
                  >
                    {formatPlainDecimal(rawSum)}
                  </span>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Discrepancy list (when DRIFT_DETECTED) */}
      {discrepancies.length > 0 && (
        <div className="space-y-2">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-red-700 dark:text-red-400">
            Account discrepancies
          </h3>
          <div className="overflow-x-auto rounded-md border border-red-300 dark:border-red-900">
            <table className="w-full border-collapse text-left text-xs">
              <thead>
                <tr className="border-b border-red-200 font-medium uppercase tracking-wider text-red-900 dark:border-red-900 dark:text-red-300">
                  <th className="px-3.5 py-2">Account</th>
                  <th className="px-3.5 py-2">Currency</th>
                  <th className="px-3.5 py-2 text-right">Cached</th>
                  <th className="px-3.5 py-2 text-right">Computed</th>
                  <th className="px-3.5 py-2 text-right">Difference</th>
                  <th className="px-3.5 py-2">Reason</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-red-200 dark:divide-red-900/60">
                {discrepancies.map((d) => (
                  <tr key={d.accountId}>
                    <td className="px-3.5 py-2 font-mono text-paper-ink dark:text-charcoal-ink">
                      {d.accountName ?? d.accountId}
                    </td>
                    <td className="px-3.5 py-2 font-mono">{d.currency}</td>
                    <td className="px-3.5 py-2 text-right font-mono tabular-figures">
                      {formatPlainDecimal(d.cachedBalance)}
                    </td>
                    <td className="px-3.5 py-2 text-right font-mono tabular-figures">
                      {formatPlainDecimal(d.computedBalance)}
                    </td>
                    <td className="px-3.5 py-2 text-right font-mono font-semibold text-red-700 tabular-figures dark:text-red-400">
                      {formatPlainDecimal(d.difference)}
                    </td>
                    <td className="px-3.5 py-2 text-paper-muted dark:text-charcoal-muted">
                      {d.reason ?? '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {report.requestId && (
        <p className="font-mono text-[11px] text-paper-muted tabular-figures dark:text-charcoal-muted">
          Report requestId: {report.requestId}
        </p>
      )}
    </Card>
  );
}

export function ReconciliationPage() {
  const queryClient = useQueryClient();
  const { pushToast } = useToast();
  const inFlightRef = useRef(false);
  const [historyPage, setHistoryPage] = useState(0);
  const [runError, setRunError] = useState<LedgerApiError | null>(null);

  const latestQuery = useQuery({
    queryKey: ['admin-reconciliation-latest'],
    queryFn: async () => {
      try {
        return await apiClient.getLatestReport();
      } catch (err) {
        if (err instanceof LedgerApiError && err.status === 404) {
          return null;
        }
        throw err;
      }
    },
  });

  const historyQuery = useQuery({
    queryKey: ['admin-reconciliation-history', historyPage],
    queryFn: () => apiClient.listReports({ page: historyPage, size: 10 }),
  });

  const runMutation = useMutation({
    mutationFn: () => apiClient.runReconciliation(),
    onSuccess: async (report) => {
      setRunError(null);
      queryClient.setQueryData(['admin-reconciliation-latest'], report);
      await queryClient.invalidateQueries({ queryKey: ['admin-reconciliation-history'] });
      pushToast({
        tone: report.status === 'OK' ? 'success' : 'error',
        title:
          report.status === 'OK' ? 'Integrity check passed (OK)' : 'Drift detected in ledger check',
        description: `${report.accountsChecked ?? 0} accounts verified.`,
      });
    },
    onError: (err) => {
      if (err instanceof LedgerApiError) {
        setRunError(err);
      } else {
        setRunError(
          new LedgerApiError({
            status: 0,
            code: 'UNKNOWN_ERROR',
            title: 'Unexpected Error',
            detail: 'Could not trigger reconciliation run.',
            friendlyMessage: 'Could not run integrity check. Please try again.',
          }),
        );
      }
    },
    onSettled: () => {
      inFlightRef.current = false;
    },
  });

  const handleRunCheck = () => {
    if (inFlightRef.current || runMutation.isPending) {
      return;
    }
    inFlightRef.current = true;
    setRunError(null);
    runMutation.mutate();
  };

  const history = historyQuery.data?.content ?? [];
  const totalPages = historyQuery.data?.totalPages ?? 0;
  const isLastPage = historyQuery.data?.last ?? historyPage + 1 >= totalPages;
  const latestError = latestQuery.error instanceof LedgerApiError ? latestQuery.error : null;

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-4 py-8 sm:px-6">
      <div className="flex flex-wrap items-start justify-between gap-4 border-b border-paper-border pb-4 dark:border-charcoal-border">
        <div className="max-w-2xl">
          <div className="flex items-center gap-1.5">
            <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
              Admin · Reconciliation
            </p>
            <Tooltip
              label="Reconciliation"
              explanation="Runs inside a READ ONLY + REPEATABLE READ PostgreSQL snapshot so it verifies every balance and transaction without blocking transfers."
            />
          </div>
          <h1 className="mt-1 text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
            Integrity Check
          </h1>
          <p className="mt-1 text-sm text-paper-muted dark:text-charcoal-muted">
            Recomputes every balance from the raw records and compares it with the stored number. It
            never changes any data.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <Link
            to="/app/admin/audit"
            className="inline-flex min-h-[44px] items-center rounded-md border border-paper-border bg-white px-3.5 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
          >
            Audit log
          </Link>
          <Button
            size="md"
            loading={runMutation.isPending}
            disabled={runMutation.isPending}
            onClick={handleRunCheck}
            leftIcon={<ShieldCheck className="h-4 w-4" aria-hidden="true" />}
          >
            Run check
          </Button>
        </div>
      </div>

      <ApiErrorAlert error={runError} />

      {latestQuery.isLoading ? (
        <Card className="space-y-4">
          <Skeleton className="h-7 w-48" />
          <div className="grid gap-3 sm:grid-cols-4">
            <Skeleton className="h-20" />
            <Skeleton className="h-20" />
            <Skeleton className="h-20" />
            <Skeleton className="h-20" />
          </div>
        </Card>
      ) : latestQuery.isError ? (
        <Card className="space-y-3">
          <ApiErrorAlert
            error={
              latestError ??
              new LedgerApiError({
                status: 0,
                code: 'INTERNAL_ERROR',
                title: 'Error',
                detail: 'Could not load latest reconciliation report.',
                friendlyMessage: 'Could not load the latest integrity report.',
              })
            }
          />
          <Button
            variant="secondary"
            size="sm"
            onClick={() => void latestQuery.refetch()}
            leftIcon={<RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
          >
            Retry
          </Button>
        </Card>
      ) : latestQuery.data ? (
        <ReportSummaryCard report={latestQuery.data} />
      ) : (
        <Card className="flex flex-wrap items-center justify-between gap-4">
          <p className="text-sm text-paper-muted dark:text-charcoal-muted">
            No integrity check reports recorded yet. Click <strong>Run check</strong> to verify the
            ledger.
          </p>
        </Card>
      )}

      {/* History list */}
      <Card className="overflow-hidden p-0 sm:p-0">
        <div className="flex items-center justify-between border-b border-paper-border px-5 py-3 dark:border-charcoal-border">
          <h2 className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
            Check history
          </h2>
          <span className="font-mono text-xs text-paper-muted tabular-figures dark:text-charcoal-muted">
            {historyQuery.data?.totalElements ?? 0} runs
          </span>
        </div>

        {historyQuery.isLoading ? (
          <div className="space-y-2.5 p-5">
            <Skeleton className="h-8 w-full" />
            <Skeleton className="h-8 w-full" />
          </div>
        ) : history.length === 0 ? (
          <p className="p-5 text-sm text-paper-muted dark:text-charcoal-muted">
            No past reconciliation runs yet.
          </p>
        ) : (
          <>
            <div className="overflow-x-auto">
              <table className="w-full border-collapse text-left text-xs">
                <thead>
                  <tr className="border-b border-paper-border font-medium uppercase tracking-wider text-paper-muted dark:border-charcoal-border dark:text-charcoal-muted">
                    <th className="px-5 py-2.5">Date</th>
                    <th className="px-5 py-2.5">Status</th>
                    <th className="px-5 py-2.5 text-right">Checked</th>
                    <th className="px-5 py-2.5 text-right">Mismatches</th>
                    <th className="px-5 py-2.5 text-right">Unbalanced tx</th>
                    <th className="px-5 py-2.5">Triggered by</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-paper-hairline dark:divide-charcoal-border">
                  {history.map((item) => (
                    <tr key={item.id}>
                      <td className="whitespace-nowrap px-5 py-2.5 font-mono text-paper-muted tabular-figures dark:text-charcoal-muted">
                        {formatTimestamp(item.createdAt)}
                      </td>
                      <td className="px-5 py-2.5">
                        <Badge tone={item.status === 'OK' ? 'balanced' : 'rose'}>
                          {item.status === 'OK' ? 'OK' : 'DRIFT DETECTED'}
                        </Badge>
                      </td>
                      <td className="px-5 py-2.5 text-right font-mono tabular-figures">
                        {item.accountsChecked ?? 0}
                      </td>
                      <td className="px-5 py-2.5 text-right font-mono tabular-figures">
                        {item.mismatchedAccounts ?? 0}
                      </td>
                      <td className="px-5 py-2.5 text-right font-mono tabular-figures">
                        {item.unbalancedTransactions ?? 0}
                      </td>
                      <td className="px-5 py-2.5 font-mono text-paper-muted dark:text-charcoal-muted">
                        {item.triggeredBy ?? '—'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="flex items-center justify-between border-t border-paper-border px-5 py-3 text-xs dark:border-charcoal-border">
              <span className="font-mono text-paper-muted tabular-figures dark:text-charcoal-muted">
                Page {historyPage + 1} of {Math.max(totalPages, 1)}
              </span>
              <div className="flex items-center gap-2">
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={historyPage === 0 || historyQuery.isFetching}
                  onClick={() => {
                    setHistoryPage((p) => Math.max(0, p - 1));
                  }}
                  leftIcon={<ChevronLeft className="h-3.5 w-3.5" aria-hidden="true" />}
                >
                  Previous
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={isLastPage || historyQuery.isFetching}
                  onClick={() => {
                    setHistoryPage((p) => p + 1);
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
    </div>
  );
}

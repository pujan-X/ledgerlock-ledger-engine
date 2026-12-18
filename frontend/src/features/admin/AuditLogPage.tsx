import { useQuery } from '@tanstack/react-query';
import { ChevronDown, ChevronLeft, ChevronRight, RefreshCw } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { apiClient } from '../../api/client';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Badge } from '../../components/ui/Badge';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Input } from '../../components/ui/Input';
import { Select } from '../../components/ui/Select';
import { Skeleton } from '../../components/ui/Skeleton';
import { formatTimestamp } from '../../lib/date';

const AUDIT_PAGE_SIZES = [20, 50, 100] as const;

interface AuditFilters {
  entity: string;
  entityId: string;
  requestId: string;
}

const EMPTY_FILTERS: AuditFilters = {
  entity: '',
  entityId: '',
  requestId: '',
};

export function AuditLogPage() {
  const [draft, setDraft] = useState<AuditFilters>(EMPTY_FILTERS);
  const [applied, setApplied] = useState<AuditFilters>(EMPTY_FILTERS);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState<number>(20);

  const auditQuery = useQuery({
    queryKey: [
      'admin-audit-log',
      applied.entity,
      applied.entityId,
      applied.requestId,
      page,
      pageSize,
    ],
    queryFn: () =>
      apiClient.queryAuditLog({
        entity: applied.entity.trim() || undefined,
        entityId: applied.entityId.trim() || undefined,
        requestId: applied.requestId.trim() || undefined,
        page,
        size: Math.min(pageSize, 100),
      }),
  });

  const handleApplyFilters = (e: FormEvent) => {
    e.preventDefault();
    setPage(0);
    setApplied(draft);
  };

  const handleResetFilters = () => {
    setDraft(EMPTY_FILTERS);
    setApplied(EMPTY_FILTERS);
    setPage(0);
  };

  const rows = auditQuery.data?.content ?? [];
  const totalPages = auditQuery.data?.totalPages ?? 0;
  const totalElements = auditQuery.data?.totalElements ?? 0;
  const isLastPage = auditQuery.data?.last ?? page + 1 >= totalPages;
  const queryError = auditQuery.error instanceof LedgerApiError ? auditQuery.error : null;

  return (
    <div className="mx-auto max-w-6xl space-y-6 px-4 py-6 sm:px-6 sm:py-8">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b border-paper-border pb-5 dark:border-night-border">
        <div>
          <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
            Admin · Append-only trail
          </p>
          <h1 className="mt-1 font-serif text-2xl font-semibold tracking-tight text-ink sm:text-3xl dark:text-night-ink">
            Audit Log
          </h1>
          <p className="mt-1 text-sm text-ink-muted dark:text-night-muted">
            Immutable audit events for logins, lockouts, wallets, transfers, reversals, and
            reconciliation runs.
          </p>
        </div>

        <Link
          to="/app/admin"
          className="inline-flex min-h-[44px] items-center rounded-lg border border-paper-border bg-paper-card px-4 text-sm font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
        >
          Back to Integrity Check
        </Link>
      </div>

      {/* Filters */}
      <Card>
        <form onSubmit={handleApplyFilters} className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <Input
            label="Entity"
            placeholder="TRANSACTION, ACCOUNT, AUTH..."
            value={draft.entity}
            onChange={(e) => {
              setDraft((prev) => ({ ...prev, entity: e.target.value }));
            }}
          />

          <Input
            label="Entity ID"
            placeholder="UUID or email"
            className="font-mono"
            value={draft.entityId}
            onChange={(e) => {
              setDraft((prev) => ({ ...prev, entityId: e.target.value }));
            }}
          />

          <Input
            label="Request ID"
            placeholder="X-Request-ID"
            className="font-mono"
            value={draft.requestId}
            onChange={(e) => {
              setDraft((prev) => ({ ...prev, requestId: e.target.value }));
            }}
          />

          <Select
            label="Page size (max 100)"
            value={String(pageSize)}
            onChange={(e) => {
              setPageSize(Math.min(100, Number.parseInt(e.target.value, 10)));
              setPage(0);
            }}
          >
            {AUDIT_PAGE_SIZES.map((size) => (
              <option key={size} value={size}>
                {size} rows
              </option>
            ))}
          </Select>

          <div className="flex flex-wrap items-center gap-2 sm:col-span-2 lg:col-span-4">
            <Button type="submit" size="sm">
              Apply filters
            </Button>
            <Button type="button" variant="secondary" size="sm" onClick={handleResetFilters}>
              Clear filters
            </Button>
          </div>
        </form>
      </Card>

      {/* Results table */}
      <Card className="overflow-hidden p-0 sm:p-0">
        <div className="flex items-center justify-between border-b border-paper-border px-5 py-3.5 dark:border-night-border">
          <h2 className="text-sm font-semibold text-ink dark:text-night-ink">Events</h2>
          <span className="font-mono text-xs text-ink-muted tabular-figures dark:text-night-muted">
            {totalElements} matching {totalElements === 1 ? 'record' : 'records'}
          </span>
        </div>

        {auditQuery.isLoading ? (
          <div className="space-y-3 p-5">
            <Skeleton className="h-9 w-full" />
            <Skeleton className="h-9 w-full" />
            <Skeleton className="h-9 w-full" />
          </div>
        ) : auditQuery.isError ? (
          <div className="space-y-3 p-5">
            <ApiErrorAlert
              error={
                queryError ??
                new LedgerApiError({
                  status: 0,
                  code: 'INTERNAL_ERROR',
                  title: 'Error',
                  detail: 'Could not query audit logs.',
                  friendlyMessage: 'Could not load audit logs right now.',
                })
              }
            />
            <Button
              variant="secondary"
              size="sm"
              onClick={() => void auditQuery.refetch()}
              leftIcon={<RefreshCw className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />}
            >
              Retry
            </Button>
          </div>
        ) : rows.length === 0 ? (
          <p className="p-6 text-sm text-ink-muted dark:text-night-muted">
            No audit records match the selected filters.
          </p>
        ) : (
          <>
            <div className="hidden overflow-x-auto sm:block">
              <table className="w-full border-collapse text-left text-xs">
                <thead>
                  <tr className="border-b border-paper-border bg-paper text-[11px] font-medium uppercase tracking-[0.06em] text-ink-muted dark:border-night-border dark:bg-night dark:text-night-muted">
                    <th className="px-4 py-2.5">Date</th>
                    <th className="px-4 py-2.5">Action</th>
                    <th className="px-4 py-2.5">Entity</th>
                    <th className="px-4 py-2.5">Entity ID</th>
                    <th className="px-4 py-2.5">Actor</th>
                    <th className="px-4 py-2.5">Request ID</th>
                    <th className="px-4 py-2.5">Payload</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-paper-hairline dark:divide-night-border">
                  {rows.map((row) => (
                    <tr key={row.id ?? `${row.action ?? ''}-${row.createdAt ?? ''}`}>
                      <td className="whitespace-nowrap px-4 py-2.5 font-mono text-ink-muted tabular-figures dark:text-night-muted">
                        {formatTimestamp(row.createdAt)}
                      </td>
                      <td className="px-4 py-2.5">
                        <Badge tone="neutral">{row.action ?? '—'}</Badge>
                      </td>
                      <td className="px-4 py-2.5 font-mono text-ink dark:text-night-ink">
                        {row.entity ?? '—'}
                      </td>
                      <td className="max-w-[160px] truncate px-4 py-2.5 font-mono text-ink-muted tabular-figures dark:text-night-muted">
                        {row.entityId ?? '—'}
                      </td>
                      <td className="max-w-[160px] truncate px-4 py-2.5 font-mono text-ink dark:text-night-ink">
                        {row.actor ?? '—'}
                      </td>
                      <td className="max-w-[150px] truncate px-4 py-2.5 font-mono text-ink-muted tabular-figures dark:text-night-muted">
                        {row.requestId ?? '—'}
                      </td>
                      <td className="px-4 py-2.5">
                        {row.payload && Object.keys(row.payload).length > 0 ? (
                          <details>
                            <summary className="cursor-pointer font-medium text-brass-ink dark:text-brass-dark">
                              View data
                            </summary>
                            <pre className="mt-1.5 max-w-xs overflow-x-auto rounded-lg border border-paper-hairline bg-paper p-2 font-mono text-[11px] text-ink dark:border-night-border dark:bg-night dark:text-night-ink">
                              {JSON.stringify(row.payload, null, 2)}
                            </pre>
                          </details>
                        ) : (
                          '—'
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            {/* Stacked row cards below 640px */}
            <div className="divide-y divide-paper-hairline sm:hidden dark:divide-night-border">
              {rows.map((row) => (
                <div
                  key={row.id ?? `${row.action ?? ''}-${row.createdAt ?? ''}`}
                  className="px-4 py-3 text-xs"
                >
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0">
                      <p className="font-mono font-semibold text-ink dark:text-night-ink">
                        {row.action ?? '—'}
                      </p>
                      <p className="mt-0.5 font-mono text-[11px] text-ink-muted tabular-figures dark:text-night-muted">
                        {formatTimestamp(row.createdAt)}
                      </p>
                    </div>
                    <Badge tone="neutral">{row.entity ?? '—'}</Badge>
                  </div>

                  <details className="mt-2">
                    <summary className="inline-flex min-h-[36px] cursor-pointer items-center gap-1 font-medium text-brass-ink dark:text-brass-dark">
                      <span>Details</span>
                      <ChevronDown className="h-3.5 w-3.5" strokeWidth={1.5} aria-hidden="true" />
                    </summary>
                    <div className="mt-2 space-y-1 rounded-lg border border-paper-hairline bg-paper p-2.5 font-mono text-[11px] dark:border-night-border dark:bg-night">
                      <p className="break-all">Entity ID: {row.entityId ?? '—'}</p>
                      <p className="break-all">Actor: {row.actor ?? '—'}</p>
                      <p className="break-all">Request ID: {row.requestId ?? '—'}</p>
                      {row.payload && Object.keys(row.payload).length > 0 && (
                        <pre className="mt-1.5 overflow-x-auto rounded border border-paper-hairline bg-paper-card p-2 text-[10px] dark:border-night-border dark:bg-night-surface">
                          {JSON.stringify(row.payload, null, 2)}
                        </pre>
                      )}
                    </div>
                  </details>
                </div>
              ))}
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3 border-t border-paper-border px-5 py-3 text-xs dark:border-night-border">
              <span className="font-mono text-ink-muted tabular-figures dark:text-night-muted">
                Page {page + 1} of {Math.max(totalPages, 1)}
              </span>
              <div className="flex items-center gap-2">
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={page === 0 || auditQuery.isFetching}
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
                  disabled={isLastPage || auditQuery.isFetching}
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
    </div>
  );
}

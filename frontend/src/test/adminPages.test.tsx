import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { apiClient, type ReconciliationReportResponse } from '../api/client';
import { LedgerApiError } from '../api/errors';
import { AppShell } from '../components/layout/AppShell';
import { ToastProvider } from '../components/ui/Toast';
import { AuditLogPage } from '../features/admin/AuditLogPage';
import { ReconciliationPage } from '../features/admin/ReconciliationPage';
import { AuthProvider } from '../features/auth/AuthContext';
import { AdminRoute, ProtectedRoute } from '../features/auth/RouteGuards';
import { DashboardPage } from '../features/dashboard/DashboardPage';
import { ThemeProvider } from '../lib/theme';

function mockSession(role: 'ADMIN' | 'CUSTOMER') {
  window.sessionStorage.setItem('ledgerlock_refresh_token', 'jwt-refresh-1');
  vi.spyOn(apiClient, 'refreshSession').mockResolvedValue({
    tokenType: 'Bearer',
    accessToken: 'jwt-access-1',
    expiresInSeconds: 900,
    refreshToken: 'jwt-refresh-2',
    user: {
      id: role === 'ADMIN' ? 'admin-1' : 'cust-1',
      email: role === 'ADMIN' ? 'admin@ledgerlock.dev' : 'cust@ledgerlock.dev',
      fullName: role === 'ADMIN' ? 'System Admin' : 'Regular Customer',
      roles: [role],
      createdAt: '2026-12-15T09:00:00Z',
    },
  });
  vi.spyOn(apiClient, 'listAccounts').mockResolvedValue({
    content: [],
    page: 0,
    size: 100,
    totalElements: 0,
    totalPages: 0,
    last: true,
  });
}

function renderAdminApp(initialRoute: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <ToastProvider>
          <AuthProvider>
            <MemoryRouter initialEntries={[initialRoute]}>
              <AppShell>
                <Routes>
                  <Route element={<ProtectedRoute />}>
                    <Route path="/app" element={<DashboardPage mode="dashboard" />} />
                  </Route>
                  <Route element={<AdminRoute />}>
                    <Route path="/app/admin" element={<ReconciliationPage />} />
                    <Route path="/app/admin/audit" element={<AuditLogPage />} />
                  </Route>
                </Routes>
              </AppShell>
            </MemoryRouter>
          </AuthProvider>
        </ToastProvider>
      </ThemeProvider>
    </QueryClientProvider>,
  );
}

describe('Admin Integrity Check, Audit Log, and role isolation', () => {
  it('hides admin navigation and redirects non-admin customers away from admin routes', async () => {
    mockSession('CUSTOMER');
    renderAdminApp('/app/admin');

    expect(await screen.findByText('Hello, Regular Customer')).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /Integrity Check/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /Audit Log/i })).not.toBeInTheDocument();
  });

  it('runs integrity check and displays OK and DRIFT_DETECTED results cleanly', async () => {
    const user = userEvent.setup();
    mockSession('ADMIN');

    const okReport: ReconciliationReportResponse = {
      id: 'rep-ok-1',
      status: 'OK',
      accountsChecked: 6,
      mismatchedAccounts: 0,
      totalDiscrepancyCount: 0,
      unbalancedTransactions: 0,
      totalDebits: 5000,
      totalCredits: 5000,
      globalBalanced: true,
      currencyTotals: { INR: 0, USD: 0 },
      discrepancies: [],
      triggeredBy: 'admin@ledgerlock.dev',
      requestId: 'req-rec-1',
      createdAt: '2026-12-15T13:00:00Z',
    };

    const driftReport: ReconciliationReportResponse = {
      id: 'rep-drift-2',
      status: 'DRIFT_DETECTED',
      accountsChecked: 6,
      mismatchedAccounts: 1,
      totalDiscrepancyCount: 1,
      unbalancedTransactions: 0,
      totalDebits: 5000,
      totalCredits: 5000,
      globalBalanced: true,
      currencyTotals: { INR: 0 },
      discrepancies: [
        {
          accountId: 'acc-tampered-1',
          accountName: 'Tampered Wallet',
          currency: 'INR',
          cachedBalance: 999,
          computedBalance: 500,
          difference: 499,
          reason: 'cached_balance mismatch',
        },
      ],
      triggeredBy: 'admin@ledgerlock.dev',
      requestId: 'req-rec-2',
      createdAt: '2026-12-15T13:05:00Z',
    };

    vi.spyOn(apiClient, 'getLatestReport').mockRejectedValueOnce(
      new LedgerApiError({
        status: 404,
        code: 'RESOURCE_NOT_FOUND',
        title: 'Not Found',
        detail: 'No reports yet',
        friendlyMessage: 'We could not find the requested record.',
      }),
    );
    vi.spyOn(apiClient, 'listReports').mockResolvedValue({
      content: [okReport],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      last: true,
    });
    const runSpy = vi
      .spyOn(apiClient, 'runReconciliation')
      .mockResolvedValueOnce(okReport)
      .mockResolvedValueOnce(driftReport);

    renderAdminApp('/app/admin');

    expect(await screen.findByText(/It never changes any data\./i)).toBeInTheDocument();
    expect(await screen.findByText(/No integrity check reports recorded yet/i)).toBeInTheDocument();

    // First run -> OK
    await user.click(screen.getByRole('button', { name: /Run check/i }));
    await waitFor(() => {
      expect(runSpy).toHaveBeenCalledTimes(1);
    });
    const zeroTotals = await screen.findAllByText('0.00');
    expect(zeroTotals.length).toBeGreaterThanOrEqual(2);
    expect(screen.getAllByText('OK').length).toBeGreaterThanOrEqual(1);

    // Second run -> DRIFT DETECTED
    await user.click(screen.getByRole('button', { name: /Run check/i }));
    expect((await screen.findAllByText('DRIFT DETECTED')).length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText('Tampered Wallet').length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText('499.00').length).toBeGreaterThanOrEqual(1);
  });

  it('filters and paginates audit logs on /app/admin/audit', async () => {
    const user = userEvent.setup();
    mockSession('ADMIN');

    const auditSpy = vi.spyOn(apiClient, 'queryAuditLog').mockResolvedValue({
      content: [
        {
          id: 91,
          requestId: 'req-audit-91',
          actor: 'admin@ledgerlock.dev',
          action: 'RECONCILIATION_COMPLETED',
          entity: 'RECONCILIATION',
          entityId: 'rep-ok-1',
          payload: { status: 'OK', accountsChecked: 6 },
          createdAt: '2026-12-15T13:00:00Z',
        },
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      last: true,
    });

    renderAdminApp('/app/admin/audit');

    expect((await screen.findAllByText('RECONCILIATION_COMPLETED')).length).toBeGreaterThanOrEqual(
      1,
    );
    expect(screen.getAllByText(/req-audit-91/i).length).toBeGreaterThanOrEqual(1);

    await user.type(screen.getByLabelText(/^Entity$/i), 'TRANSACTION');
    await user.type(screen.getByLabelText(/Request ID/i), 'req-tx-123');
    await user.click(screen.getByRole('button', { name: /Apply filters/i }));

    await waitFor(() => {
      expect(auditSpy).toHaveBeenLastCalledWith({
        entity: 'TRANSACTION',
        entityId: undefined,
        requestId: 'req-tx-123',
        page: 0,
        size: 20,
      });
    });
  });
});

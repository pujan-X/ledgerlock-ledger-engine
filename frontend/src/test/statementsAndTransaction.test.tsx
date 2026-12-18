import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { apiClient, type AccountResponse, type TransactionResponse } from '../api/client';
import { ToastProvider } from '../components/ui/Toast';
import { AuthProvider } from '../features/auth/AuthContext';
import { StatementsPage } from '../features/statements/StatementsPage';
import { TransactionDetailPage } from '../features/transactions/TransactionDetailPage';
import { ThemeProvider } from '../lib/theme';

const WALLET_A: AccountResponse = {
  id: '11111111-1111-4111-8111-111111111111',
  ownerId: 'user-1',
  name: 'Main INR Wallet',
  type: 'CUSTOMER_WALLET',
  currency: 'INR',
  balance: 350,
  allowOverdraft: false,
  status: 'ACTIVE',
};

const WALLET_B: AccountResponse = {
  id: '22222222-2222-4222-8222-222222222222',
  ownerId: 'user-1',
  name: 'Savings INR Wallet',
  type: 'CUSTOMER_WALLET',
  currency: 'INR',
  balance: 150,
  allowOverdraft: false,
  status: 'ACTIVE',
};

function setupAuthenticatedWallets() {
  window.sessionStorage.setItem('ledgerlock_refresh_token', 'jwt-refresh-1');
  vi.spyOn(apiClient, 'refreshSession').mockResolvedValue({
    tokenType: 'Bearer',
    accessToken: 'jwt-access-1',
    expiresInSeconds: 900,
    refreshToken: 'jwt-refresh-2',
    user: {
      id: 'user-1',
      email: 'alice@example.com',
      fullName: 'Alice Morgan',
      roles: ['CUSTOMER'],
      createdAt: '2026-12-15T10:00:00Z',
    },
  });
  vi.spyOn(apiClient, 'listAccounts').mockResolvedValue({
    content: [WALLET_A, WALLET_B],
    page: 0,
    size: 100,
    totalElements: 2,
    totalPages: 1,
    last: true,
  });
}

function renderStatementsRouter(initialPath: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <ToastProvider>
          <AuthProvider>
            <MemoryRouter initialEntries={[initialPath]}>
              <Routes>
                <Route path="/app/statements" element={<StatementsPage />} />
                <Route path="/app/transactions/:id" element={<TransactionDetailPage />} />
              </Routes>
            </MemoryRouter>
          </AuthProvider>
        </ToastProvider>
      </ThemeProvider>
    </QueryClientProvider>,
  );
}

describe('Statements and Transaction Detail double-entry screens', () => {
  it('renders paginated newest-first ledger statement and navigates to balanced double-entry transfer detail', async () => {
    const user = userEvent.setup();
    setupAuthenticatedWallets();

    const entriesSpy = vi
      .spyOn(apiClient, 'getAccountEntries')
      .mockResolvedValueOnce({
        content: [
          {
            id: 202,
            transactionId: 'tx-transfer-150',
            accountId: WALLET_A.id,
            direction: 'DEBIT',
            amount: 150,
            balanceAfter: 350,
            createdAt: '2026-12-15T12:05:00Z',
          },
          {
            id: 201,
            transactionId: 'tx-deposit-500',
            accountId: WALLET_A.id,
            direction: 'CREDIT',
            amount: 500,
            balanceAfter: 500,
            createdAt: '2026-12-15T12:00:00Z',
          },
        ],
        page: 0,
        size: 20,
        totalElements: 22,
        totalPages: 2,
        last: false,
      })
      .mockResolvedValueOnce({
        content: [
          {
            id: 200,
            transactionId: 'tx-older-100',
            accountId: WALLET_A.id,
            direction: 'CREDIT',
            amount: 100,
            balanceAfter: 100,
            createdAt: '2026-12-14T09:00:00Z',
          },
        ],
        page: 1,
        size: 20,
        totalElements: 22,
        totalPages: 2,
        last: true,
      });

    const txTransfer: TransactionResponse = {
      id: 'tx-transfer-150',
      idempotencyKey: 'tr-key-150',
      type: 'TRANSFER',
      status: 'POSTED',
      description: 'Monthly reserve',
      reference: 'RES-150',
      requestId: 'req-tx-150',
      createdAt: '2026-12-15T12:05:00Z',
      entries: [
        {
          id: 202,
          transactionId: 'tx-transfer-150',
          accountId: WALLET_A.id,
          direction: 'DEBIT',
          amount: 150,
          balanceAfter: 350,
          createdAt: '2026-12-15T12:05:00Z',
        },
        {
          id: 203,
          transactionId: 'tx-transfer-150',
          accountId: WALLET_B.id,
          direction: 'CREDIT',
          amount: 150,
          balanceAfter: 150,
          createdAt: '2026-12-15T12:05:00Z',
        },
      ],
    };
    vi.spyOn(apiClient, 'getTransaction').mockResolvedValueOnce(txTransfer);

    renderStatementsRouter('/app/statements');

    expect(await screen.findByText('Ledger statement')).toBeInTheDocument();
    expect(await screen.findByRole('columnheader', { name: 'Date' })).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: 'Description' })).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: 'Money out' })).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: 'Money in' })).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: 'Balance' })).toBeInTheDocument();

    expect((await screen.findAllByText('150.00')).length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText('350.00').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('Page 1 of 2')).toBeInTheDocument();

    // Paginate to page 2 then render receipt link
    await user.click(screen.getByRole('button', { name: /Next/i }));
    expect(await screen.findByText('Page 2 of 2')).toBeInTheDocument();
    expect(entriesSpy).toHaveBeenCalledWith(WALLET_A.id, { page: 1, size: 20 });

    // Render entry and navigate directly via receipt link
    const entryLinks = screen.getAllByRole('link', { name: /View entry/i });
    const firstEntryLink = entryLinks[0];
    if (!firstEntryLink) {
      throw new Error('Expected View entry link');
    }
    await user.click(firstEntryLink);

    expect(await screen.findByText('Transaction detail')).toBeInTheDocument();
    expect(screen.getByText(/Balanced: 150\.00 = 150\.00/i)).toBeInTheDocument();
    expect(screen.getByText(/Money out of Main INR Wallet/i)).toBeInTheDocument();
    expect(screen.getByText(/Money into Savings INR Wallet/i)).toBeInTheDocument();
    expect(screen.getByText('tr-key-150')).toBeInTheDocument();
    expect(screen.getByText('req-tx-150')).toBeInTheDocument();
    expect(screen.getByText('Monthly reserve')).toBeInTheDocument();
  });

  it('explains the opposing side as Demo bank vault for deposits', async () => {
    setupAuthenticatedWallets();

    vi.spyOn(apiClient, 'getTransaction').mockResolvedValueOnce({
      id: 'tx-deposit-500',
      idempotencyKey: 'dep-key-500',
      type: 'DEPOSIT',
      status: 'POSTED',
      requestId: 'req-dep-500',
      createdAt: '2026-12-15T12:00:00Z',
      entries: [
        {
          id: 301,
          transactionId: 'tx-deposit-500',
          accountId: '99999999-9999-4999-8999-999999999999',
          direction: 'DEBIT',
          amount: 500,
          balanceAfter: -500,
          createdAt: '2026-12-15T12:00:00Z',
        },
        {
          id: 302,
          transactionId: 'tx-deposit-500',
          accountId: WALLET_A.id,
          direction: 'CREDIT',
          amount: 500,
          balanceAfter: 500,
          createdAt: '2026-12-15T12:00:00Z',
        },
      ],
    });

    renderStatementsRouter('/app/transactions/tx-deposit-500');

    expect(await screen.findByText(/Balanced: 500\.00 = 500\.00/i)).toBeInTheDocument();
    expect(await screen.findByText(/Money out of Demo bank vault/i)).toBeInTheDocument();
    expect(await screen.findByText(/Money into Main INR Wallet/i)).toBeInTheDocument();
  });
});

import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { apiClient, type AccountResponse, type TransactionResponse } from '../api/client';
import { LedgerApiError } from '../api/errors';
import { ToastProvider } from '../components/ui/Toast';
import { AuthProvider } from '../features/auth/AuthContext';
import { DepositPage } from '../features/transfers/DepositPage';
import { TransferPage } from '../features/transfers/TransferPage';
import { ThemeProvider } from '../lib/theme';

const SENDER_WALLET: AccountResponse = {
  id: '11111111-1111-4111-8111-111111111111',
  ownerId: 'user-1',
  name: 'Primary INR Wallet',
  type: 'CUSTOMER_WALLET',
  currency: 'INR',
  balance: 1000,
  allowOverdraft: false,
  status: 'ACTIVE',
};

const RECIPIENT_OWN_WALLET: AccountResponse = {
  id: '22222222-2222-4222-8222-222222222222',
  ownerId: 'user-1',
  name: 'Reserve INR Wallet',
  type: 'CUSTOMER_WALLET',
  currency: 'INR',
  balance: 200,
  allowOverdraft: false,
  status: 'ACTIVE',
};

function setupAuthAndAccounts(wallets: AccountResponse[] = [SENDER_WALLET, RECIPIENT_OWN_WALLET]) {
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
    content: wallets,
    page: 0,
    size: 100,
    totalElements: wallets.length,
    totalPages: 1,
    last: true,
  });
}

function renderRoute(initialEntry: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <ToastProvider>
          <AuthProvider>
            <MemoryRouter initialEntries={[initialEntry]}>
              <Routes>
                <Route path="/app/deposit" element={<DepositPage />} />
                <Route path="/app/transfer" element={<TransferPage />} />
              </Routes>
            </MemoryRouter>
          </AuthProvider>
        </ToastProvider>
      </ThemeProvider>
    </QueryClientProvider>,
  );
}

describe('Deposits, Transfers, Confirmation & Idempotency UX', () => {
  it('enforces sane deposit cap, reuses Idempotency-Key across retry of same intent, generates new key on change, and guards double-click', async () => {
    const user = userEvent.setup();
    setupAuthAndAccounts([SENDER_WALLET]);

    const capturedKeys: string[] = [];
    vi.spyOn(apiClient, 'deposit')
      .mockImplementationOnce((_body, key) => {
        capturedKeys.push(key);
        return Promise.reject(
          new LedgerApiError({
            status: 500,
            code: 'INTERNAL_ERROR',
            title: 'Server Error',
            detail: 'Transient error',
            friendlyMessage: 'Something went wrong on the server. Please try again in a moment.',
            requestId: 'req-dep-fail-1',
          }),
        );
      })
      .mockImplementationOnce(async (_body, key, onConflictRetry) => {
        capturedKeys.push(key);
        onConflictRetry?.(1, 1);
        await new Promise((resolve) => setTimeout(resolve, 25));
        return {
          replayed: false,
          data: {
            id: 'tx-dep-1',
            idempotencyKey: key,
            type: 'DEPOSIT',
            status: 'POSTED',
            entries: [],
          },
        };
      });

    renderRoute('/app/deposit');

    const amountInput = await screen.findByLabelText(/Amount \(INR\)/i);
    await user.clear(amountInput);
    await user.type(amountInput, '100000.01');
    await user.click(screen.getByRole('button', { name: /Add test money/i }));

    expect(
      await screen.findByText(/Enter a positive amount up to 100,000\.00/i),
    ).toBeInTheDocument();
    expect(capturedKeys).toHaveLength(0);

    await user.clear(amountInput);
    await user.type(amountInput, '250.00');

    // First failed submit
    await user.click(screen.getByRole('button', { name: /Add test money/i }));
    expect(await screen.findByText(/requestId: req-dep-fail-1/i)).toBeInTheDocument();

    // Retry same intent with double-click: must reuse exact same key & fire only once
    await user.dblClick(screen.getByRole('button', { name: /Add test money/i }));
    expect(await screen.findByText(/Test deposit recorded/i)).toBeInTheDocument();

    expect(capturedKeys).toHaveLength(2);
    expect(capturedKeys[0]).toBe(capturedKeys[1]);

    // Starting a new deposit generates a fresh Idempotency-Key
    await user.click(screen.getByRole('button', { name: /Add more test money/i }));
    const nextAmount = await screen.findByLabelText(/Amount \(INR\)/i);
    await user.clear(nextAmount);
    await user.type(nextAmount, '100.00');
    const newKeyDisplay = screen.getByText(/^dep-/i).textContent;
    expect(newKeyDisplay).not.toBe(capturedKeys[0]);
  });

  it('requires confirmation step, guards double-click, displays 409 auto-retry, and proves replay with Retry demo', async () => {
    const user = userEvent.setup();
    setupAuthAndAccounts();

    const transferPayloadSample: TransactionResponse = {
      id: 'tx-transfer-999',
      type: 'TRANSFER',
      status: 'POSTED',
      createdAt: '2026-12-15T10:00:00Z',
      entries: [],
    };

    const recordedCalls: Array<{ to: string; amount: string; key: string }> = [];
    const transferSpy = vi
      .spyOn(apiClient, 'transfer')
      .mockImplementationOnce(async (body, key, onConflictRetry) => {
        recordedCalls.push({ to: body.toAccountId, amount: body.amount, key });
        onConflictRetry?.(1, 1);
        await new Promise((resolve) => setTimeout(resolve, 25));
        return {
          replayed: false,
          data: { ...transferPayloadSample, idempotencyKey: key },
        };
      })
      .mockImplementationOnce((body, key) => {
        recordedCalls.push({ to: body.toAccountId, amount: body.amount, key });
        return Promise.resolve({
          replayed: true,
          data: { ...transferPayloadSample, idempotencyKey: key },
        });
      });

    renderRoute('/app/transfer');

    const amountInput = await screen.findByLabelText(/Amount \(INR\)/i);
    await user.type(amountInput, '150.50');
    await user.click(screen.getByRole('button', { name: /Review transfer/i }));

    // Confirmation step must show recipient and amount before firing API call
    expect(await screen.findByText(/Confirm transfer/i)).toBeInTheDocument();
    expect(screen.getByText(/You are sending/i)).toBeInTheDocument();
    expect(transferSpy).not.toHaveBeenCalled();

    // Double-click Confirm and send -> only ONE network request fired
    await user.dblClick(screen.getByRole('button', { name: /Confirm and send/i }));

    expect(await screen.findByText(/Transfer posted/i)).toBeInTheDocument();
    expect(transferSpy).toHaveBeenCalledTimes(1);

    // Click Retry demo -> sends exact same Idempotency-Key and shows replay banner
    await user.click(screen.getByRole('button', { name: /^Retry demo$/i }));

    const replayNotices = await screen.findAllByText(
      /This request was already processed, so you were not charged twice\./i,
    );
    expect(replayNotices.length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText(/Idempotent-Replayed: true/i)).toBeInTheDocument();
    expect(recordedCalls).toHaveLength(2);
    expect(recordedCalls[0]?.key).toBe(recordedCalls[1]?.key);
    expect(recordedCalls[0]?.amount).toBe('150.50');
  });

  it('supports sending to another person ID and shows friendly INSUFFICIENT_FUNDS and RATE_LIMITED errors with requestId', async () => {
    const user = userEvent.setup();
    setupAuthAndAccounts([SENDER_WALLET]);

    vi.spyOn(apiClient, 'transfer')
      .mockRejectedValueOnce(
        new LedgerApiError({
          status: 422,
          code: 'INSUFFICIENT_FUNDS',
          title: 'Insufficient Funds',
          detail: 'Balance too low',
          friendlyMessage:
            "Your wallet doesn't have enough money for that yet. Add test money first or send a smaller amount.",
          requestId: 'req-funds-422',
        }),
      )
      .mockRejectedValueOnce(
        new LedgerApiError({
          status: 429,
          code: 'RATE_LIMITED',
          title: 'Too Many Requests',
          detail: 'Money-movement rate limit exceeded',
          friendlyMessage: 'Too many attempts, try again in 15s.',
          retryAfterSeconds: 15,
          requestId: 'req-rate-429',
        }),
      );

    renderRoute('/app/transfer');

    // Switch to another person's account ID
    await user.click(await screen.findByLabelText(/Another person's ID/i));
    expect(
      screen.getByText(/Ask the recipient to copy their wallet ID from their Dashboard/i),
    ).toBeInTheDocument();

    await user.type(
      screen.getByLabelText(/Recipient account ID/i),
      '99999999-9999-4999-8999-999999999999',
    );
    await user.type(screen.getByLabelText(/Amount \(INR\)/i), '9000.00');
    await user.click(screen.getByRole('button', { name: /Review transfer/i }));

    await user.click(await screen.findByRole('button', { name: /Confirm and send/i }));

    expect(
      await screen.findByText(/Your wallet doesn't have enough money for that yet/i),
    ).toBeInTheDocument();
    expect(screen.getByText(/requestId: req-funds-422/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Confirm and send/i }));
    await waitFor(() => {
      expect(screen.getByText(/Too many attempts, try again in 15s\./i)).toBeInTheDocument();
    });
    expect(screen.getByText(/requestId: req-rate-429/i)).toBeInTheDocument();
  });
});

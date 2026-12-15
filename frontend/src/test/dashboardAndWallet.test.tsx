import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { apiClient, type AccountResponse } from '../api/client';
import { ToastProvider } from '../components/ui/Toast';
import { AuthProvider } from '../features/auth/AuthContext';
import { DashboardPage } from '../features/dashboard/DashboardPage';
import { ThemeProvider } from '../lib/theme';

function makeAuthResponse() {
  return {
    tokenType: 'Bearer',
    accessToken: 'jwt-access-1',
    expiresInSeconds: 900,
    refreshToken: 'jwt-refresh-1',
    user: {
      id: 'user-1',
      email: 'alice@example.com',
      fullName: 'Alice Morgan',
      roles: ['CUSTOMER' as const],
      createdAt: '2026-12-15T10:00:00Z',
    },
  };
}

function renderDashboard() {
  window.sessionStorage.setItem('ledgerlock_refresh_token', 'jwt-refresh-1');
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <ToastProvider>
          <AuthProvider>
            <MemoryRouter>
              <DashboardPage mode="dashboard" />
            </MemoryRouter>
          </AuthProvider>
        </ToastProvider>
      </ThemeProvider>
    </QueryClientProvider>,
  );
}

describe('Dashboard, currency totals, Create Wallet, Copy ID & Quick Tour', () => {
  it('renders per-currency BigInt totals, copies wallet ID, creates wallet once on double-click, and dismisses Quick Tour', async () => {
    const user = userEvent.setup();
    const writeTextSpy = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText: writeTextSpy },
    });

    const accounts: AccountResponse[] = [
      {
        id: '11111111-1111-4111-8111-111111111111',
        ownerId: 'user-1',
        name: 'Primary INR Wallet',
        type: 'CUSTOMER_WALLET',
        currency: 'INR',
        balance: 500.25,
        allowOverdraft: false,
        status: 'ACTIVE',
      },
      {
        id: '22222222-2222-4222-8222-222222222222',
        ownerId: 'user-1',
        name: 'Savings INR Wallet',
        type: 'CUSTOMER_WALLET',
        currency: 'INR',
        balance: 250.75,
        allowOverdraft: false,
        status: 'ACTIVE',
      },
    ];

    vi.spyOn(apiClient, 'refreshSession').mockResolvedValue(makeAuthResponse());
    vi.spyOn(apiClient, 'listAccounts').mockImplementation(() =>
      Promise.resolve({
        content: [...accounts],
        page: 0,
        size: 100,
        totalElements: accounts.length,
        totalPages: 1,
        last: true,
      }),
    );

    const createSpy = vi.spyOn(apiClient, 'createAccount').mockImplementation(async (body) => {
      await new Promise((resolve) => setTimeout(resolve, 25));
      const created: AccountResponse = {
        id: '33333333-3333-4333-8333-333333333333',
        ownerId: 'user-1',
        name: body.name,
        type: 'CUSTOMER_WALLET',
        currency: body.currency,
        balance: 0,
        allowOverdraft: false,
        status: 'ACTIVE',
      };
      accounts.push(created);
      return created;
    });

    renderDashboard();

    expect(await screen.findByText('Hello, Alice Morgan')).toBeInTheDocument();
    expect(await screen.findByText('₹751.00')).toBeInTheDocument();
    expect(screen.getByText('Primary INR Wallet')).toBeInTheDocument();
    expect(screen.getByText('Savings INR Wallet')).toBeInTheDocument();

    // Copy Account ID works
    await user.click(
      screen.getByRole('button', { name: /Copy account ID for Primary INR Wallet/i }),
    );
    expect(writeTextSpy).toHaveBeenCalledWith('11111111-1111-4111-8111-111111111111');

    // Quick Tour dismiss + restore works
    expect(screen.getByLabelText(/Quick tour checklist/i)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Dismiss quick tour/i }));
    expect(screen.queryByLabelText(/Quick tour checklist/i)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Show quick tour/i }));
    expect(screen.getByLabelText(/Quick tour checklist/i)).toBeInTheDocument();

    // Create Wallet modal + double-click only triggers ONE POST
    const openCreateButtons = screen.getAllByRole('button', { name: /Create wallet/i });
    const firstCreateButton = openCreateButtons[0];
    if (!firstCreateButton) {
      throw new Error('Expected Create wallet button');
    }
    await user.click(firstCreateButton);
    const dialog = screen.getByRole('dialog');
    await user.type(within(dialog).getByLabelText(/Wallet name/i), 'USD Travel Wallet');
    await user.selectOptions(within(dialog).getByLabelText(/^Currency$/i), 'USD');

    const submitBtn = within(dialog).getByRole('button', { name: /^Create wallet$/i });
    await user.dblClick(submitBtn);

    await waitFor(() => {
      expect(screen.getByText('USD Travel Wallet')).toBeInTheDocument();
    });
    expect(createSpy).toHaveBeenCalledTimes(1);
    expect(createSpy).toHaveBeenCalledWith({
      name: 'USD Travel Wallet',
      currency: 'USD',
      type: 'CUSTOMER_WALLET',
      allowOverdraft: false,
    });
  });
});

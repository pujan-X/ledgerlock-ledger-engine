import type { ReactElement } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppShell } from '../components/layout/AppShell';
import { ErrorBoundary } from '../components/layout/ErrorBoundary';
import { ToastProvider } from '../components/ui/Toast';
import { AuthProvider } from '../features/auth/AuthContext';
import { LoginPage } from '../features/auth/LoginPage';
import { GuestOnlyRoute, ProtectedRoute } from '../features/auth/RouteGuards';
import { NotFoundPage } from '../features/errors/NotFoundPage';
import { ThemeProvider } from '../lib/theme';

function LocationProbe() {
  const loc = useLocation();
  return <p data-testid="landed-path">{`${loc.pathname}${loc.search}`}</p>;
}

function BombComponent(): ReactElement {
  throw new Error('Sensitive internal failure at SQL line 99');
}

describe('Session expiry redirect, 404 page, and ErrorBoundary safety', () => {
  it('redirects to login with session-expired notice when refresh fails, then returns user to original path after sign in', async () => {
    const user = userEvent.setup();
    window.sessionStorage.setItem('ledgerlock_refresh_token', 'expired-refresh-token');

    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ code: 'UNAUTHORIZED', detail: 'Expired refresh token' }), {
          status: 401,
          headers: { 'Content-Type': 'application/problem+json' },
        }),
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            tokenType: 'Bearer',
            accessToken: 'fresh-access',
            expiresInSeconds: 900,
            refreshToken: 'fresh-refresh',
            user: {
              id: 'user-1',
              email: 'alice@example.com',
              fullName: 'Alice Morgan',
              roles: ['CUSTOMER'],
              createdAt: '2026-12-15T10:00:00Z',
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        ),
      );

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    render(
      <QueryClientProvider client={queryClient}>
        <ThemeProvider>
          <ToastProvider>
            <AuthProvider>
              <MemoryRouter initialEntries={['/app/statements?accountId=wallet-77']}>
                <Routes>
                  <Route element={<GuestOnlyRoute />}>
                    <Route path="/login" element={<LoginPage />} />
                  </Route>
                  <Route element={<ProtectedRoute />}>
                    <Route path="/app/statements" element={<LocationProbe />} />
                  </Route>
                </Routes>
              </MemoryRouter>
            </AuthProvider>
          </ToastProvider>
        </ThemeProvider>
      </QueryClientProvider>,
    );

    expect(
      await screen.findByRole('heading', { name: /Sign in to LedgerLock/i }),
    ).toBeInTheDocument();
    expect(
      await screen.findByText(/Your session expired\. Please sign in again to continue\./i),
    ).toBeInTheDocument();

    await user.type(screen.getByLabelText(/^Email$/i), 'alice@example.com');
    await user.type(screen.getByLabelText(/^Password$/i), 'Emerald-Vault-9921!');
    await user.click(screen.getByRole('button', { name: /^Sign in$/i }));

    await waitFor(() => {
      expect(screen.getByTestId('landed-path')).toHaveTextContent(
        '/app/statements?accountId=wallet-77',
      );
    });
  });

  it('renders 404 page for unknown paths', async () => {
    const queryClient = new QueryClient();
    render(
      <QueryClientProvider client={queryClient}>
        <ThemeProvider>
          <ToastProvider>
            <AuthProvider>
              <MemoryRouter initialEntries={['/non-existent-route']}>
                <AppShell>
                  <Routes>
                    <Route path="*" element={<NotFoundPage />} />
                  </Routes>
                </AppShell>
              </MemoryRouter>
            </AuthProvider>
          </ToastProvider>
        </ThemeProvider>
      </QueryClientProvider>,
    );

    expect(await screen.findByText(/404 · Page not found/i)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Back to home/i })).toBeInTheDocument();
  });

  it('catches render exceptions in ErrorBoundary without showing stack traces or internal details', () => {
    const consoleSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);

    render(
      <ErrorBoundary>
        <BombComponent />
      </ErrorBoundary>,
    );

    expect(screen.getByText(/Something went wrong displaying this view/i)).toBeInTheDocument();
    expect(screen.queryByText(/Sensitive internal failure/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/SQL line 99/i)).not.toBeInTheDocument();

    consoleSpy.mockRestore();
  });
});

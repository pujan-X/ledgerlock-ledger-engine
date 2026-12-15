import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { ToastProvider } from '../components/ui/Toast';
import { AuthProvider } from '../features/auth/AuthContext';
import { LoginPage } from '../features/auth/LoginPage';
import { RegisterPage } from '../features/auth/RegisterPage';
import { ProtectedRoute } from '../features/auth/RouteGuards';
import { DashboardPage } from '../features/dashboard/DashboardPage';
import { ThemeProvider } from '../lib/theme';

function renderWithProviders(initialRoute: string) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <ToastProvider>
          <AuthProvider>
            <MemoryRouter initialEntries={[initialRoute]}>
              <Routes>
                <Route path="/register" element={<RegisterPage />} />
                <Route path="/login" element={<LoginPage />} />
                <Route element={<ProtectedRoute />}>
                  <Route path="/app" element={<DashboardPage />} />
                </Route>
              </Routes>
            </MemoryRouter>
          </AuthProvider>
        </ToastProvider>
      </ThemeProvider>
    </QueryClientProvider>,
  );
}

describe('Auth forms (Register & Login)', () => {
  it('validates live password checklist and renders generic 202 confirmation copy', async () => {
    const user = userEvent.setup();
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          status: 'ACCEPTED',
          message:
            'If the provided email is eligible, registration has been completed. Please sign in.',
        }),
        { status: 202, headers: { 'Content-Type': 'application/json' } },
      ),
    );

    renderWithProviders('/register');

    expect(
      screen.getByText(/Use a throwaway email and password\. Demo only\./i),
    ).toBeInTheDocument();

    await user.type(screen.getByLabelText(/Display name/i), 'Alice Morgan');
    await user.type(screen.getByLabelText(/Throwaway email/i), 'alice@example.com');

    // Weak common password rejected client-side
    const passwordInput = screen.getByLabelText(/^Password$/i);
    await user.type(passwordInput, 'password12345');
    expect(await screen.findByText(/Password is too common/i)).toBeInTheDocument();

    // Password containing email local-part rejected client-side
    await user.clear(passwordInput);
    await user.type(passwordInput, 'my-alice-vault-99');
    expect(await screen.findByText(/must not contain your email/i)).toBeInTheDocument();

    // Strong compliant password passes all 4 checks
    await user.clear(passwordInput);
    await user.type(passwordInput, 'Emerald-Vault-9921!');
    expect(screen.getByText('4/4 checks')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Submit registration/i }));

    expect(
      await screen.findByRole('heading', { name: /Registration submitted, now sign in\./i }),
    ).toBeInTheDocument();
    expect(fetchSpy).toHaveBeenCalledTimes(1);
  });

  it('displays 429 Retry-After countdown and technical requestId details on login error', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            code: 'UNAUTHORIZED',
            title: 'Unauthorized',
            detail: 'Invalid email or password',
            requestId: 'req-401-xyz',
          }),
          { status: 401, headers: { 'Content-Type': 'application/problem+json' } },
        ),
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            code: 'RATE_LIMITED',
            title: 'Too Many Requests',
            detail: 'Too many login attempts',
            requestId: 'req-429-abc',
          }),
          {
            status: 429,
            headers: {
              'Content-Type': 'application/problem+json',
              'Retry-After': '42',
            },
          },
        ),
      );

    renderWithProviders('/login');

    await user.type(screen.getByLabelText(/^Email$/i), 'bob@example.com');
    await user.type(screen.getByLabelText(/^Password$/i), 'WrongPass-123456');
    await user.click(screen.getByRole('button', { name: /^Sign in$/i }));

    expect(await screen.findByText(/accounts lock for 15 minutes/i)).toBeInTheDocument();
    expect(screen.getByText(/requestId: req-401-xyz/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^Sign in$/i }));
    expect(await screen.findByText(/Too many attempts, try again in 42s\./i)).toBeInTheDocument();
  });

  it('logs in cleanly and redirects into protected /app workspace', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            tokenType: 'Bearer',
            accessToken: 'jwt-access-demo',
            expiresInSeconds: 900,
            refreshToken: 'jwt-refresh-demo',
            user: {
              id: 'user-99',
              email: 'alice@example.com',
              fullName: 'Alice Morgan',
              roles: ['CUSTOMER'],
              createdAt: '2026-12-13T10:00:00Z',
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        ),
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            content: [],
            page: 0,
            size: 100,
            totalElements: 0,
            totalPages: 0,
            last: true,
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        ),
      );

    renderWithProviders('/login');

    await user.type(screen.getByLabelText(/^Email$/i), 'alice@example.com');
    await user.type(screen.getByLabelText(/^Password$/i), 'Emerald-Vault-9921!');
    await user.click(screen.getByRole('button', { name: /^Sign in$/i }));

    await waitFor(() => {
      expect(screen.getByText(/Hello, Alice Morgan/i)).toBeInTheDocument();
    });
    expect(screen.getByText('CUSTOMER ROLE')).toBeInTheDocument();
    expect(screen.queryByText('Admin Access Enabled')).not.toBeInTheDocument();
    expect(window.sessionStorage.getItem('ledgerlock_refresh_token')).toBe('jwt-refresh-demo');
  });

  it('shows clear CORS guidance with technical details on public endpoint 403', async () => {
    const user = userEvent.setup();
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response('Invalid CORS request', {
        status: 403,
        headers: { 'Content-Type': 'text/plain' },
      }),
    );

    renderWithProviders('/register');

    await user.type(screen.getByLabelText(/Display name/i), 'Alice Morgan');
    await user.type(screen.getByLabelText(/Throwaway email/i), 'alice@example.com');
    await user.type(screen.getByLabelText(/^Password$/i), 'Emerald-Vault-9921!');
    await user.click(screen.getByRole('button', { name: /Submit registration/i }));

    expect(await screen.findByText(/CORS_ALLOWED_ORIGINS/i)).toBeInTheDocument();
    expect(screen.getByText(/detail: Invalid CORS request/i)).toBeInTheDocument();
  });
});

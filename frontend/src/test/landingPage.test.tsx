import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AppShell } from '../components/layout/AppShell';
import { ToastProvider } from '../components/ui/Toast';
import { AuthProvider } from '../features/auth/AuthContext';
import { LandingPage } from '../features/landing/LandingPage';
import { ThemeProvider } from '../lib/theme';

describe('Landing page & global shell', () => {
  it('renders plain-English hero, realistic Example T-account & statement, 3 steps, correctness guarantees, and feedback modal', async () => {
    const user = userEvent.setup();
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <ThemeProvider>
          <ToastProvider>
            <AuthProvider>
              <MemoryRouter>
                <AppShell>
                  <LandingPage />
                </AppShell>
              </MemoryRouter>
            </AuthProvider>
          </ToastProvider>
        </ThemeProvider>
      </QueryClientProvider>,
    );

    expect(
      screen.getByText(/Demo only\. Fake money\. Do not enter real personal or financial data\./i),
    ).toBeInTheDocument();
    expect(
      screen.getByRole('heading', {
        name: /Every rupee is recorded twice, so the books always balance\./i,
      }),
    ).toBeInTheDocument();
    expect(screen.getByText(/Example · Double-Entry T-Account/i)).toBeInTheDocument();
    expect(screen.getByText(/Example · Mock Statement \(Wallet A\)/i)).toBeInTheDocument();
    expect(screen.getByText(/Balanced: 500\.00 = 500\.00/i)).toBeInTheDocument();
    expect(screen.getByText('Never lose a cent')).toBeInTheDocument();
    expect(screen.getByText('Safe to retry')).toBeInTheDocument();
    expect(screen.getByText('Always provable')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /GitHub/i })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Swagger UI/i })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /README/i })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Open feedback/i }));
    const feedbackLink = await screen.findByRole('link', { name: /Open feedback form/i });
    expect(feedbackLink).toHaveAttribute('href', 'https://forms.gle/9odokcGBZFX5P1uD7');
    expect(feedbackLink).toHaveAttribute('target', '_blank');
    expect(feedbackLink).toHaveAttribute('rel', 'noopener noreferrer');
  });
});

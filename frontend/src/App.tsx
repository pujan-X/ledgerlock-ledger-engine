import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MotionConfig } from 'framer-motion';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { AppShell } from './components/layout/AppShell';
import { ErrorBoundary } from './components/layout/ErrorBoundary';
import { ToastProvider } from './components/ui/Toast';
import { AuditLogPage } from './features/admin/AuditLogPage';
import { ReconciliationPage } from './features/admin/ReconciliationPage';
import { AuthProvider } from './features/auth/AuthContext';
import { LoginPage } from './features/auth/LoginPage';
import { RegisterPage } from './features/auth/RegisterPage';
import { AdminRoute, GuestOnlyRoute, ProtectedRoute } from './features/auth/RouteGuards';
import { DashboardPage } from './features/dashboard/DashboardPage';
import { NotFoundPage } from './features/errors/NotFoundPage';
import { LandingPage } from './features/landing/LandingPage';
import { StatementsPage } from './features/statements/StatementsPage';
import { TransactionDetailPage } from './features/transactions/TransactionDetailPage';
import { DepositPage } from './features/transfers/DepositPage';
import { TransferPage } from './features/transfers/TransferPage';
import { ThemeProvider } from './lib/theme';

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
});

export function App() {
  return (
    <ErrorBoundary>
      <QueryClientProvider client={queryClient}>
        <ThemeProvider>
          <MotionConfig reducedMotion="user">
            <ToastProvider>
              <AuthProvider>
                <BrowserRouter>
                  <AppShell>
                    <Routes>
                      <Route path="/" element={<LandingPage />} />
                      <Route element={<GuestOnlyRoute />}>
                        <Route path="/login" element={<LoginPage />} />
                        <Route path="/register" element={<RegisterPage />} />
                      </Route>
                      <Route element={<ProtectedRoute />}>
                        <Route path="/app" element={<DashboardPage mode="dashboard" />} />
                        <Route path="/app/wallets" element={<DashboardPage mode="wallets" />} />
                        <Route path="/app/deposit" element={<DepositPage />} />
                        <Route path="/app/transfer" element={<TransferPage />} />
                        <Route path="/app/statements" element={<StatementsPage />} />
                        <Route path="/app/transactions/:id" element={<TransactionDetailPage />} />
                      </Route>
                      <Route element={<AdminRoute />}>
                        <Route path="/app/admin" element={<ReconciliationPage />} />
                        <Route path="/app/admin/audit" element={<AuditLogPage />} />
                      </Route>
                      <Route path="*" element={<NotFoundPage />} />
                    </Routes>
                  </AppShell>
                </BrowserRouter>
              </AuthProvider>
            </ToastProvider>
          </MotionConfig>
        </ThemeProvider>
      </QueryClientProvider>
    </ErrorBoundary>
  );
}

export default App;

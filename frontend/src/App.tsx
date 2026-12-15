import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MotionConfig } from 'framer-motion';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AppShell } from './components/layout/AppShell';
import { ToastProvider } from './components/ui/Toast';
import { AuthProvider } from './features/auth/AuthContext';
import { LoginPage } from './features/auth/LoginPage';
import { RegisterPage } from './features/auth/RegisterPage';
import { GuestOnlyRoute, ProtectedRoute } from './features/auth/RouteGuards';
import { DashboardPage } from './features/dashboard/DashboardPage';
import { PhasePlaceholderPage } from './features/dashboard/PhasePlaceholderPage';
import { LandingPage } from './features/landing/LandingPage';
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
                      <Route
                        path="/app/statements"
                        element={<PhasePlaceholderPage section="Statements" />}
                      />
                      <Route path="/app/admin" element={<PhasePlaceholderPage section="Admin" />} />
                    </Route>
                    <Route path="*" element={<Navigate to="/" replace />} />
                  </Routes>
                </AppShell>
              </BrowserRouter>
            </AuthProvider>
          </ToastProvider>
        </MotionConfig>
      </ThemeProvider>
    </QueryClientProvider>
  );
}

export default App;

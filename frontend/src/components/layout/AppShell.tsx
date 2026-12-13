import { useEffect, useState, type ReactNode } from 'react';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import { LockKeyhole, LogOut, Moon, ShieldCheck, Sun } from 'lucide-react';
import { apiClient } from '../../api/client';
import { useAuth } from '../../features/auth/authContextValue';
import { useTheme } from '../../lib/themeContext';
import { FeedbackWidget } from '../feedback/FeedbackWidget';
import { Badge } from '../ui/Badge';
import { Button } from '../ui/Button';
import { ColdStartBanner } from './ColdStartBanner';
import { DemoBanner } from './DemoBanner';

export function AppShell({ children }: { children: ReactNode }) {
  const { theme, toggleTheme } = useTheme();
  const { isAuthenticated, isAdmin, user, logout } = useAuth();
  const navigate = useNavigate();
  const [coldStartVisible, setColdStartVisible] = useState(false);
  const [signingOut, setSigningOut] = useState(false);

  useEffect(() => {
    return apiClient.subscribeColdStart(setColdStartVisible);
  }, []);

  const handleLogout = async () => {
    setSigningOut(true);
    try {
      await logout();
      navigate('/login');
    } finally {
      setSigningOut(false);
    }
  };

  return (
    <div className="fintech-grid flex min-h-screen flex-col">
      <DemoBanner />
      <ColdStartBanner visible={coldStartVisible} />

      <header className="sticky top-0 z-30 border-b border-slate-200/80 bg-white/80 backdrop-blur-md dark:border-slate-800/80 dark:bg-canvas-dark/80">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-3 px-4 py-3 sm:px-6">
          <Link
            to={isAuthenticated ? '/app' : '/'}
            className="flex min-h-[44px] items-center gap-2.5 rounded-xl pr-2 text-lg font-bold tracking-tight text-slate-900 dark:text-white"
          >
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-emerald-500 text-slate-950 shadow-sm shadow-emerald-500/30">
              <LockKeyhole className="h-5 w-5" aria-hidden="true" />
            </span>
            <span>LedgerLock</span>
          </Link>

          <nav aria-label="Main navigation" className="flex items-center gap-2 sm:gap-3">
            {isAuthenticated && (
              <>
                <NavLink
                  to="/app"
                  className={({ isActive }) =>
                    `inline-flex min-h-[44px] items-center rounded-xl px-3 text-sm font-medium transition-colors ${
                      isActive
                        ? 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300'
                        : 'text-slate-700 hover:bg-slate-100 dark:text-slate-300 dark:hover:bg-white/5'
                    }`
                  }
                >
                  Overview
                </NavLink>
                {isAdmin && (
                  <NavLink
                    to="/app"
                    aria-label="Admin tools preview"
                    className="hidden min-h-[44px] items-center gap-1.5 rounded-xl border border-teal-500/30 bg-teal-500/10 px-3 text-xs font-semibold text-teal-700 dark:text-teal-300 sm:inline-flex"
                  >
                    <ShieldCheck className="h-4 w-4" aria-hidden="true" />
                    <span>Admin</span>
                  </NavLink>
                )}
              </>
            )}

            <button
              type="button"
              onClick={toggleTheme}
              aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
              className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-xl border border-slate-200 bg-white text-slate-700 transition-colors hover:bg-slate-100 dark:border-slate-800 dark:bg-surface-dark dark:text-slate-200 dark:hover:bg-elevated-dark"
            >
              {theme === 'dark' ? (
                <Sun className="h-4 w-4 text-amber-400" aria-hidden="true" />
              ) : (
                <Moon className="h-4 w-4 text-slate-700" aria-hidden="true" />
              )}
            </button>

            {isAuthenticated && user ? (
              <div className="flex items-center gap-2">
                <div className="hidden items-center gap-2 sm:flex">
                  <Badge tone={isAdmin ? 'teal' : 'emerald'}>
                    {isAdmin ? 'ADMIN' : 'CUSTOMER'}
                  </Badge>
                  <span className="max-w-[140px] truncate text-sm font-medium text-slate-700 dark:text-slate-200">
                    {user.fullName}
                  </span>
                </div>
                <Button
                  variant="secondary"
                  size="sm"
                  loading={signingOut}
                  onClick={() => void handleLogout()}
                  leftIcon={<LogOut className="h-4 w-4" aria-hidden="true" />}
                >
                  Sign out
                </Button>
              </div>
            ) : (
              <div className="flex items-center gap-2">
                <Link
                  to="/login"
                  className="inline-flex min-h-[44px] items-center justify-center rounded-xl px-3.5 text-sm font-semibold text-slate-700 transition-colors hover:bg-slate-100 dark:text-slate-200 dark:hover:bg-white/5"
                >
                  Sign in
                </Link>
                <Link
                  to="/register"
                  className="inline-flex min-h-[44px] items-center justify-center rounded-xl bg-emerald-500 px-4 text-sm font-semibold text-slate-950 shadow-sm shadow-emerald-500/25 transition-colors hover:bg-emerald-400"
                >
                  Try the demo
                </Link>
              </div>
            )}
          </nav>
        </div>
      </header>

      <main className="flex-1">{children}</main>

      <FeedbackWidget />
    </div>
  );
}

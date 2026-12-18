import { useEffect, useState, type ReactNode } from 'react';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import {
  ArrowLeftRight,
  ClipboardList,
  FileSpreadsheet,
  LayoutDashboard,
  LogOut,
  Moon,
  PlusCircle,
  ShieldCheck,
  Sun,
  Wallet,
} from 'lucide-react';
import { apiClient } from '../../api/client';
import { useAuth } from '../../features/auth/authContextValue';
import { useTheme } from '../../lib/themeContext';
import { FeedbackWidget } from '../feedback/FeedbackWidget';
import { Badge } from '../ui/Badge';
import { Button } from '../ui/Button';
import { ColdStartBanner } from './ColdStartBanner';
import { DemoBanner } from './DemoBanner';

const APP_NAV_ITEMS = [
  { to: '/app', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/app/wallets', label: 'Wallets', icon: Wallet, end: false },
  { to: '/app/deposit', label: 'Add test money', icon: PlusCircle, end: false },
  { to: '/app/transfer', label: 'Send money', icon: ArrowLeftRight, end: false },
  { to: '/app/statements', label: 'Statements', icon: FileSpreadsheet, end: false },
];

function BrandMark() {
  return (
    <span
      className="flex h-7 w-7 items-center justify-center rounded-md border border-paper-border bg-white text-xs font-semibold text-ledger dark:border-charcoal-border dark:bg-charcoal-surface dark:text-ledger-darkAccent"
      aria-hidden="true"
    >
      LL
    </span>
  );
}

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

  if (isAuthenticated && user) {
    return (
      <div className="flex min-h-screen flex-col bg-paper text-paper-ink dark:bg-charcoal dark:text-charcoal-ink">
        <a
          href="#main-content"
          className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-md focus:bg-ledger focus:px-4 focus:py-2 focus:text-sm focus:font-medium focus:text-white"
        >
          Skip to main content
        </a>
        <DemoBanner />
        <ColdStartBanner visible={coldStartVisible} />

        {/* Mobile top navigation bar */}
        <header className="sticky top-0 z-30 border-b border-paper-border bg-white px-4 py-2.5 md:hidden dark:border-charcoal-border dark:bg-charcoal-surface">
          <div className="flex items-center justify-between gap-2">
            <Link
              to="/app"
              className="flex min-h-[44px] items-center gap-2 text-sm font-semibold tracking-tight"
            >
              <BrandMark />
              <span>LedgerLock</span>
            </Link>

            <div className="flex items-center gap-1.5">
              <button
                type="button"
                onClick={toggleTheme}
                aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
                className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-md border border-paper-border bg-white text-paper-muted hover:text-paper-ink dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-muted dark:hover:text-charcoal-ink"
              >
                {theme === 'dark' ? (
                  <Sun className="h-4 w-4" aria-hidden="true" />
                ) : (
                  <Moon className="h-4 w-4" aria-hidden="true" />
                )}
              </button>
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
          </div>

          <nav
            aria-label="Mobile workspace navigation"
            className="mt-2 flex items-center gap-1 overflow-x-auto pb-1"
          >
            {APP_NAV_ITEMS.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                className={({ isActive }) =>
                  `inline-flex min-h-[44px] shrink-0 items-center gap-1.5 rounded-md px-3 text-xs font-medium transition-colors ${
                    isActive
                      ? 'bg-paper-subtle text-ledger dark:bg-charcoal-elevated dark:text-emerald-400'
                      : 'text-paper-muted hover:bg-paper-subtle dark:text-charcoal-muted dark:hover:bg-charcoal-elevated'
                  }`
                }
              >
                <item.icon className="h-3.5 w-3.5" aria-hidden="true" />
                <span>{item.label}</span>
              </NavLink>
            ))}
            {isAdmin && (
              <>
                <NavLink
                  to="/app/admin"
                  end
                  className={({ isActive }) =>
                    `inline-flex min-h-[44px] shrink-0 items-center gap-1.5 rounded-md px-3 text-xs font-medium transition-colors ${
                      isActive
                        ? 'bg-paper-subtle text-ledger dark:bg-charcoal-elevated dark:text-ledger-darkAccent'
                        : 'text-paper-muted hover:bg-paper-subtle dark:text-charcoal-muted dark:hover:bg-charcoal-elevated'
                    }`
                  }
                >
                  <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Integrity Check</span>
                </NavLink>
                <NavLink
                  to="/app/admin/audit"
                  className={({ isActive }) =>
                    `inline-flex min-h-[44px] shrink-0 items-center gap-1.5 rounded-md px-3 text-xs font-medium transition-colors ${
                      isActive
                        ? 'bg-paper-subtle text-ledger dark:bg-charcoal-elevated dark:text-ledger-darkAccent'
                        : 'text-paper-muted hover:bg-paper-subtle dark:text-charcoal-muted dark:hover:bg-charcoal-elevated'
                    }`
                  }
                >
                  <ClipboardList className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Audit Log</span>
                </NavLink>
              </>
            )}
          </nav>
        </header>

        {/* Desktop sidebar + main area */}
        <div className="flex flex-1">
          <aside className="hidden w-60 shrink-0 flex-col justify-between border-r border-paper-border bg-white p-4 md:flex dark:border-charcoal-border dark:bg-charcoal-surface">
            <div className="space-y-6">
              <div className="flex items-center justify-between">
                <Link
                  to="/app"
                  className="flex min-h-[44px] items-center gap-2.5 text-sm font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink"
                >
                  <BrandMark />
                  <span>LedgerLock</span>
                </Link>
                <button
                  type="button"
                  onClick={toggleTheme}
                  aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
                  className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-md border border-paper-border text-paper-muted transition-colors hover:bg-paper-subtle hover:text-paper-ink dark:border-charcoal-border dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink"
                >
                  {theme === 'dark' ? (
                    <Sun className="h-4 w-4" aria-hidden="true" />
                  ) : (
                    <Moon className="h-4 w-4" aria-hidden="true" />
                  )}
                </button>
              </div>

              <nav aria-label="Main navigation" className="space-y-1">
                {APP_NAV_ITEMS.map((item) => (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    end={item.end}
                    className={({ isActive }) =>
                      `flex min-h-[44px] items-center gap-2.5 rounded-md px-3 text-sm font-medium transition-colors ${
                        isActive
                          ? 'bg-paper-subtle text-ledger dark:bg-charcoal-elevated dark:text-emerald-400'
                          : 'text-paper-muted hover:bg-paper-subtle hover:text-paper-ink dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink'
                      }`
                    }
                  >
                    <item.icon className="h-4 w-4" aria-hidden="true" />
                    <span>{item.label}</span>
                  </NavLink>
                ))}
                {isAdmin && (
                  <div className="mt-4 space-y-1 border-t border-paper-hairline pt-3 dark:border-charcoal-border">
                    <p className="px-3 pb-1 font-mono text-[11px] font-medium uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
                      Admin
                    </p>
                    <NavLink
                      to="/app/admin"
                      end
                      className={({ isActive }) =>
                        `flex min-h-[44px] items-center gap-2.5 rounded-md px-3 text-sm font-medium transition-colors ${
                          isActive
                            ? 'bg-paper-subtle text-ledger dark:bg-charcoal-elevated dark:text-emerald-400'
                            : 'text-paper-muted hover:bg-paper-subtle hover:text-paper-ink dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink'
                        }`
                      }
                    >
                      <ShieldCheck className="h-4 w-4" aria-hidden="true" />
                      <span>Integrity Check</span>
                    </NavLink>
                    <NavLink
                      to="/app/admin/audit"
                      className={({ isActive }) =>
                        `flex min-h-[44px] items-center gap-2.5 rounded-md px-3 text-sm font-medium transition-colors ${
                          isActive
                            ? 'bg-paper-subtle text-ledger dark:bg-charcoal-elevated dark:text-emerald-400'
                            : 'text-paper-muted hover:bg-paper-subtle hover:text-paper-ink dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink'
                        }`
                      }
                    >
                      <ClipboardList className="h-4 w-4" aria-hidden="true" />
                      <span>Audit Log</span>
                    </NavLink>
                  </div>
                )}
              </nav>
            </div>

            <div className="space-y-3 border-t border-paper-border pt-4 dark:border-charcoal-border">
              <div className="space-y-1">
                <div className="flex items-center justify-between gap-2">
                  <span className="truncate text-sm font-medium text-paper-ink dark:text-charcoal-ink">
                    {user.fullName}
                  </span>
                  <Badge tone={isAdmin ? 'balanced' : 'neutral'}>
                    {isAdmin ? 'ADMIN' : 'CUSTOMER'}
                  </Badge>
                </div>
                <p className="truncate font-mono text-xs text-paper-muted dark:text-charcoal-muted">
                  {user.email}
                </p>
              </div>
              <Button
                variant="secondary"
                size="sm"
                loading={signingOut}
                onClick={() => void handleLogout()}
                leftIcon={<LogOut className="h-4 w-4" aria-hidden="true" />}
                className="w-full"
              >
                Sign out
              </Button>
            </div>
          </aside>

          <main id="main-content" tabIndex={-1} className="min-w-0 flex-1 focus:outline-none">
            {children}
          </main>
        </div>

        <FeedbackWidget />
      </div>
    );
  }

  return (
    <div className="flex min-h-screen flex-col bg-paper text-paper-ink dark:bg-charcoal dark:text-charcoal-ink">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-md focus:bg-ledger focus:px-4 focus:py-2 focus:text-sm focus:font-medium focus:text-white"
      >
        Skip to main content
      </a>
      <DemoBanner />
      <ColdStartBanner visible={coldStartVisible} />

      <header className="border-b border-paper-border bg-white dark:border-charcoal-border dark:bg-charcoal-surface">
        <div className="mx-auto flex max-w-5xl items-center justify-between gap-3 px-4 py-2.5 sm:px-6">
          <Link
            to="/"
            className="flex min-h-[44px] items-center gap-2.5 text-sm font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink"
          >
            <BrandMark />
            <span>LedgerLock</span>
          </Link>

          <nav aria-label="Main navigation" className="flex items-center gap-2">
            <button
              type="button"
              onClick={toggleTheme}
              aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
              className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-md border border-paper-border bg-white text-paper-muted transition-colors hover:bg-paper-subtle hover:text-paper-ink dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-muted dark:hover:bg-charcoal-elevated dark:hover:text-charcoal-ink"
            >
              {theme === 'dark' ? (
                <Sun className="h-4 w-4" aria-hidden="true" />
              ) : (
                <Moon className="h-4 w-4" aria-hidden="true" />
              )}
            </button>

            <Link
              to="/login"
              className="inline-flex min-h-[44px] items-center justify-center rounded-md px-3 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
            >
              Sign in
            </Link>
            <Link
              to="/register"
              className="inline-flex min-h-[44px] items-center justify-center rounded-md bg-ledger px-4 text-sm font-medium text-white transition-colors hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
            >
              Try the demo
            </Link>
          </nav>
        </div>
      </header>

      <main id="main-content" tabIndex={-1} className="flex-1 focus:outline-none">
        {children}
      </main>

      <FeedbackWidget />
    </div>
  );
}

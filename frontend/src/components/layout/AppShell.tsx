import { useEffect, useState, type ReactNode } from 'react';
import { Link, NavLink, useLocation, useNavigate } from 'react-router';
import {
  ArrowLeftRight,
  BookOpenCheck,
  ClipboardList,
  FileSpreadsheet,
  LayoutDashboard,
  LogOut,
  Menu,
  Moon,
  PlusCircle,
  ShieldCheck,
  Sun,
  Wallet,
  X,
} from 'lucide-react';
import { apiClient } from '../../api/client';
import { useAuth } from '../../features/auth/authContextValue';
import { getInitials } from '../../lib/formatId';
import { useTheme } from '../../lib/themeContext';
import { FeedbackWidget } from '../feedback/FeedbackWidget';
import { Badge } from '../ui/Badge';
import { Button } from '../ui/Button';
import { ColdStartBanner } from './ColdStartBanner';
import { DemoBanner } from './DemoBanner';

const APP_NAV_ITEMS = [
  { to: '/app', label: 'Dashboard', shortLabel: 'Home', icon: LayoutDashboard, end: true },
  { to: '/app/wallets', label: 'Wallets', shortLabel: 'Wallets', icon: Wallet, end: false },
  {
    to: '/app/deposit',
    label: 'Add test money',
    shortLabel: 'Deposit',
    icon: PlusCircle,
    end: false,
  },
  {
    to: '/app/transfer',
    label: 'Send money',
    shortLabel: 'Send',
    icon: ArrowLeftRight,
    end: false,
  },
  {
    to: '/app/statements',
    label: 'Statements',
    shortLabel: 'Ledger',
    icon: FileSpreadsheet,
    end: false,
  },
];

function resolvePageTitle(pathname: string): string {
  if (pathname === '/app') return 'Dashboard';
  if (pathname.startsWith('/app/wallets')) return 'Wallets';
  if (pathname.startsWith('/app/deposit')) return 'Add test money';
  if (pathname.startsWith('/app/transfer')) return 'Send money';
  if (pathname.startsWith('/app/statements')) return 'Statements';
  if (pathname.startsWith('/app/transactions')) return 'Transaction detail';
  if (pathname.startsWith('/app/admin/audit')) return 'Audit Log';
  if (pathname.startsWith('/app/admin')) return 'Integrity Check';
  return 'LedgerLock';
}

function BrandLockup({ dark = false }: { dark?: boolean }) {
  return (
    <span className="inline-flex shrink-0 items-center gap-2 sm:gap-2.5">
      <span
        className={`flex h-7 w-7 items-center justify-center rounded-lg border sm:h-8 sm:w-8 ${
          dark ? 'border-white/15 bg-white/10 text-brass-dark' : 'border-ink/15 bg-ink text-paper'
        }`}
        aria-hidden="true"
      >
        <BookOpenCheck className="h-4 w-4" strokeWidth={1.5} />
      </span>
      <span
        className={`font-serif text-sm font-semibold tracking-tight sm:text-base ${
          dark ? 'text-paper' : 'text-ink dark:text-night-ink'
        }`}
      >
        LedgerLock
      </span>
    </span>
  );
}

export function AppShell({ children }: { children: ReactNode }) {
  const { theme, toggleTheme } = useTheme();
  const { isAuthenticated, isAdmin, user, logout } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();
  const [coldStartVisible, setColdStartVisible] = useState(false);
  const [signingOut, setSigningOut] = useState(false);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  useEffect(() => {
    return apiClient.subscribeColdStart(setColdStartVisible);
  }, []);

  // Close mobile slide-over on navigation or Escape
  useEffect(() => {
    setMobileMenuOpen(false);
  }, [location.pathname, location.search]);

  useEffect(() => {
    if (!mobileMenuOpen) {
      return;
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setMobileMenuOpen(false);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [mobileMenuOpen]);

  const handleLogout = async () => {
    setSigningOut(true);
    try {
      await logout();
      void navigate('/login');
    } finally {
      setSigningOut(false);
    }
  };

  if (isAuthenticated && user) {
    const pageTitle = resolvePageTitle(location.pathname);
    const initials = getInitials(user.fullName);

    return (
      <div className="flex min-h-screen flex-col bg-paper text-ink dark:bg-night dark:text-night-ink">
        <a
          href="#main-content"
          className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-lg focus:bg-ink focus:px-4 focus:py-2 focus:text-sm focus:font-medium focus:text-white"
        >
          Skip to main content
        </a>
        <DemoBanner />
        <ColdStartBanner visible={coldStartVisible} />

        <div className="flex flex-1">
          {/* Desktop Ink Navy Sidebar (>= 1024px) */}
          <aside className="hidden w-64 shrink-0 flex-col justify-between bg-ink text-paper lg:flex dark:border-r dark:border-night-border">
            <div className="p-5">
              <Link
                to="/app"
                className="flex min-h-[44px] items-center rounded-lg px-1 focus-visible:ring-brass-dark"
              >
                <BrandLockup dark />
              </Link>

              <p className="mt-7 px-3 text-[11px] font-medium uppercase tracking-[0.08em] text-paper/55">
                Ledger Workspace
              </p>

              <nav aria-label="Main navigation" className="mt-2 space-y-1">
                {APP_NAV_ITEMS.map((item) => (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    end={item.end}
                    className={({ isActive }) =>
                      `group relative flex min-h-[44px] items-center gap-3 rounded-lg px-3 text-sm transition-colors duration-150 ${
                        isActive
                          ? 'bg-ink-hover font-medium text-white'
                          : 'text-paper/75 hover:bg-ink-hover/60 hover:text-white'
                      }`
                    }
                  >
                    {({ isActive }) => (
                      <>
                        <span
                          aria-hidden="true"
                          className={`absolute left-0 top-2 bottom-2 w-0.5 rounded-r transition-opacity ${
                            isActive ? 'bg-brass-dark opacity-100' : 'opacity-0'
                          }`}
                        />
                        <item.icon
                          className={`h-4 w-4 shrink-0 ${
                            isActive ? 'text-brass-dark' : 'text-paper/70 group-hover:text-white'
                          }`}
                          strokeWidth={1.5}
                          aria-hidden="true"
                        />
                        <span>{item.label}</span>
                      </>
                    )}
                  </NavLink>
                ))}

                {isAdmin && (
                  <div className="pt-5">
                    <p className="px-3 pb-2 text-[11px] font-medium uppercase tracking-[0.08em] text-paper/55">
                      Administration
                    </p>
                    <div className="space-y-1">
                      <NavLink
                        to="/app/admin"
                        end
                        className={({ isActive }) =>
                          `group relative flex min-h-[44px] items-center gap-3 rounded-lg px-3 text-sm transition-colors duration-150 ${
                            isActive
                              ? 'bg-ink-hover font-medium text-white'
                              : 'text-paper/75 hover:bg-ink-hover/60 hover:text-white'
                          }`
                        }
                      >
                        {({ isActive }) => (
                          <>
                            <span
                              aria-hidden="true"
                              className={`absolute left-0 top-2 bottom-2 w-0.5 rounded-r ${
                                isActive ? 'bg-brass-dark opacity-100' : 'opacity-0'
                              }`}
                            />
                            <ShieldCheck
                              className={`h-4 w-4 shrink-0 ${
                                isActive
                                  ? 'text-brass-dark'
                                  : 'text-paper/70 group-hover:text-white'
                              }`}
                              strokeWidth={1.5}
                              aria-hidden="true"
                            />
                            <span>Integrity Check</span>
                          </>
                        )}
                      </NavLink>
                      <NavLink
                        to="/app/admin/audit"
                        className={({ isActive }) =>
                          `group relative flex min-h-[44px] items-center gap-3 rounded-lg px-3 text-sm transition-colors duration-150 ${
                            isActive
                              ? 'bg-ink-hover font-medium text-white'
                              : 'text-paper/75 hover:bg-ink-hover/60 hover:text-white'
                          }`
                        }
                      >
                        {({ isActive }) => (
                          <>
                            <span
                              aria-hidden="true"
                              className={`absolute left-0 top-2 bottom-2 w-0.5 rounded-r ${
                                isActive ? 'bg-brass-dark opacity-100' : 'opacity-0'
                              }`}
                            />
                            <ClipboardList
                              className={`h-4 w-4 shrink-0 ${
                                isActive
                                  ? 'text-brass-dark'
                                  : 'text-paper/70 group-hover:text-white'
                              }`}
                              strokeWidth={1.5}
                              aria-hidden="true"
                            />
                            <span>Audit Log</span>
                          </>
                        )}
                      </NavLink>
                    </div>
                  </div>
                )}
              </nav>
            </div>

            <div className="border-t border-white/10 p-5 text-xs text-paper/65">
              <p className="font-mono">SUM(CREDIT) − SUM(DEBIT) = 0</p>
              <p className="mt-1">Append-only double-entry engine</p>
            </div>
          </aside>

          {/* Main column with slim top bar */}
          <div className="flex min-w-0 flex-1 flex-col">
            <header className="sticky top-0 z-20 border-b border-paper-border bg-paper-card dark:border-night-border dark:bg-night-surface">
              <div className="mx-auto flex max-w-6xl items-center justify-between gap-3 px-4 py-2.5 sm:px-6">
                <div className="flex min-w-0 items-center gap-2.5">
                  <button
                    type="button"
                    onClick={() => {
                      setMobileMenuOpen(true);
                    }}
                    aria-label="Open navigation menu"
                    aria-expanded={mobileMenuOpen}
                    className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-lg border border-paper-border bg-paper-card text-ink hover:bg-paper-subtle lg:hidden dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
                  >
                    <Menu className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                  </button>
                  <div className="min-w-0">
                    <p className="truncate font-serif text-base font-semibold text-ink sm:text-lg dark:text-night-ink">
                      {pageTitle}
                    </p>
                  </div>
                </div>

                {/* User menu & theme toggle */}
                <div className="flex shrink-0 items-center gap-2">
                  <button
                    type="button"
                    onClick={toggleTheme}
                    aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
                    className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-lg border border-paper-border bg-paper-card text-ink-muted transition-colors duration-150 hover:bg-paper-subtle hover:text-ink dark:border-night-border dark:bg-night-surface dark:text-night-muted dark:hover:bg-night-elevated dark:hover:text-night-ink"
                  >
                    {theme === 'dark' ? (
                      <Sun className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                    ) : (
                      <Moon className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                    )}
                  </button>

                  <div className="hidden items-center gap-2.5 rounded-lg border border-paper-hairline bg-paper px-2.5 py-1 sm:flex dark:border-night-border dark:bg-night">
                    <span
                      aria-hidden="true"
                      className="flex h-7 w-7 items-center justify-center rounded-md bg-ink font-mono text-xs font-semibold text-paper dark:bg-night-elevated dark:text-night-ink"
                    >
                      {initials}
                    </span>
                    <span className="max-w-[140px] truncate text-xs font-medium text-ink dark:text-night-ink">
                      {user.fullName}
                    </span>
                    <Badge tone={isAdmin ? 'brass' : 'neutral'}>
                      {isAdmin ? 'ADMIN' : 'CUSTOMER'}
                    </Badge>
                  </div>

                  <Button
                    variant="secondary"
                    size="sm"
                    loading={signingOut}
                    onClick={() => void handleLogout()}
                    leftIcon={<LogOut className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />}
                  >
                    <span className="hidden sm:inline">Sign out</span>
                    <span className="sm:hidden">Out</span>
                  </Button>
                </div>
              </div>
            </header>

            <main
              id="main-content"
              tabIndex={-1}
              className="min-w-0 flex-1 pb-24 focus:outline-none lg:pb-10"
            >
              {children}
            </main>
          </div>
        </div>

        {/* Mobile / Tablet Bottom Tab Bar (< 1024px) */}
        <nav
          aria-label="Mobile workspace navigation"
          className="fixed inset-x-0 bottom-0 z-30 border-t border-paper-border bg-paper-card pb-[env(safe-area-inset-bottom)] lg:hidden dark:border-night-border dark:bg-night-surface"
        >
          <div className="mx-auto flex max-w-xl items-stretch justify-around px-1">
            {APP_NAV_ITEMS.slice(0, 4).map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                className={({ isActive }) =>
                  `flex min-h-[52px] min-w-[44px] flex-1 flex-col items-center justify-center gap-0.5 px-1 text-[11px] font-medium transition-colors duration-150 ${
                    isActive
                      ? 'text-ink dark:text-night-ink'
                      : 'text-ink-muted hover:text-ink dark:text-night-muted dark:hover:text-night-ink'
                  }`
                }
              >
                {({ isActive }) => (
                  <>
                    <item.icon
                      className={`h-4 w-4 ${isActive ? 'text-brass-ink dark:text-brass-dark' : ''}`}
                      strokeWidth={1.5}
                      aria-hidden="true"
                    />
                    <span className="truncate">{item.shortLabel}</span>
                  </>
                )}
              </NavLink>
            ))}
            <NavLink
              to={isAdmin ? '/app/admin' : '/app/statements'}
              className={({ isActive }) =>
                `flex min-h-[52px] min-w-[44px] flex-1 flex-col items-center justify-center gap-0.5 px-1 text-[11px] font-medium transition-colors duration-150 ${
                  isActive
                    ? 'text-ink dark:text-night-ink'
                    : 'text-ink-muted hover:text-ink dark:text-night-muted dark:hover:text-night-ink'
                }`
              }
            >
              {({ isActive }) => (
                <>
                  {isAdmin ? (
                    <ShieldCheck
                      className={`h-4 w-4 ${isActive ? 'text-brass-ink dark:text-brass-dark' : ''}`}
                      strokeWidth={1.5}
                      aria-hidden="true"
                    />
                  ) : (
                    <FileSpreadsheet
                      className={`h-4 w-4 ${isActive ? 'text-brass-ink dark:text-brass-dark' : ''}`}
                      strokeWidth={1.5}
                      aria-hidden="true"
                    />
                  )}
                  <span className="truncate">{isAdmin ? 'Admin' : 'Ledger'}</span>
                </>
              )}
            </NavLink>
          </div>
        </nav>

        {/* Mobile / Tablet Slide-over Navigation Drawer */}
        {mobileMenuOpen && (
          <div
            className="fixed inset-0 z-50 flex lg:hidden"
            role="dialog"
            aria-modal="true"
            aria-label="Workspace menu"
          >
            <div
              className="fixed inset-0 bg-ink/50"
              onClick={() => {
                setMobileMenuOpen(false);
              }}
            />
            <div className="relative z-10 flex w-72 max-w-[85vw] flex-col justify-between bg-ink p-5 text-paper shadow-popover">
              <div>
                <div className="flex items-center justify-between">
                  <BrandLockup dark />
                  <button
                    type="button"
                    onClick={() => {
                      setMobileMenuOpen(false);
                    }}
                    aria-label="Close navigation menu"
                    className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-lg text-paper/80 hover:bg-ink-hover hover:text-white"
                  >
                    <X className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                  </button>
                </div>

                <div className="mt-5 rounded-lg border border-white/10 bg-ink-hover/60 p-3">
                  <div className="flex items-center justify-between gap-2">
                    <span className="truncate text-sm font-medium text-white">{user.fullName}</span>
                    <Badge tone={isAdmin ? 'brass' : 'neutral'}>
                      {isAdmin ? 'ADMIN' : 'CUSTOMER'}
                    </Badge>
                  </div>
                  <p className="mt-1 truncate font-mono text-xs text-paper/70">{user.email}</p>
                </div>

                <nav aria-label="Slide-over navigation" className="mt-5 space-y-1">
                  {APP_NAV_ITEMS.map((item) => (
                    <NavLink
                      key={item.to}
                      to={item.to}
                      end={item.end}
                      className={({ isActive }) =>
                        `flex min-h-[44px] items-center gap-3 rounded-lg px-3 text-sm font-medium ${
                          isActive
                            ? 'bg-ink-hover text-white'
                            : 'text-paper/75 hover:bg-ink-hover/60 hover:text-white'
                        }`
                      }
                    >
                      <item.icon className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                      <span>{item.label}</span>
                    </NavLink>
                  ))}

                  {isAdmin && (
                    <div className="pt-4">
                      <p className="px-3 pb-1 text-[11px] font-medium uppercase tracking-[0.08em] text-paper/55">
                        Administration
                      </p>
                      <NavLink
                        to="/app/admin"
                        end
                        className={({ isActive }) =>
                          `flex min-h-[44px] items-center gap-3 rounded-lg px-3 text-sm font-medium ${
                            isActive
                              ? 'bg-ink-hover text-white'
                              : 'text-paper/75 hover:bg-ink-hover/60 hover:text-white'
                          }`
                        }
                      >
                        <ShieldCheck className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                        <span>Integrity Check</span>
                      </NavLink>
                      <NavLink
                        to="/app/admin/audit"
                        className={({ isActive }) =>
                          `flex min-h-[44px] items-center gap-3 rounded-lg px-3 text-sm font-medium ${
                            isActive
                              ? 'bg-ink-hover text-white'
                              : 'text-paper/75 hover:bg-ink-hover/60 hover:text-white'
                          }`
                        }
                      >
                        <ClipboardList className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                        <span>Audit Log</span>
                      </NavLink>
                    </div>
                  )}
                </nav>
              </div>
            </div>
          </div>
        )}

        <FeedbackWidget />
      </div>
    );
  }

  // Public shell (Landing, Login, Register, 404)
  return (
    <div className="flex min-h-screen flex-col bg-paper text-ink dark:bg-night dark:text-night-ink">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-lg focus:bg-ink focus:px-4 focus:py-2 focus:text-sm focus:font-medium focus:text-white"
      >
        Skip to main content
      </a>
      <DemoBanner />
      <ColdStartBanner visible={coldStartVisible} />

      <header className="border-b border-paper-border bg-paper-card dark:border-night-border dark:bg-night-surface">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-2 px-3 py-2 sm:px-6 sm:py-2.5">
          <Link to="/" className="flex min-h-[44px] shrink-0 items-center">
            <BrandLockup />
          </Link>

          <nav aria-label="Main navigation" className="flex shrink-0 items-center gap-1 sm:gap-2">
            <button
              type="button"
              onClick={toggleTheme}
              aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
              className="inline-flex min-h-[44px] min-w-[44px] shrink-0 items-center justify-center rounded-lg border border-paper-border bg-paper-card text-ink-muted transition-colors duration-150 hover:bg-paper-subtle hover:text-ink dark:border-night-border dark:bg-night-surface dark:text-night-muted dark:hover:bg-night-elevated dark:hover:text-night-ink"
            >
              {theme === 'dark' ? (
                <Sun className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
              ) : (
                <Moon className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
              )}
            </button>

            <Link
              to="/login"
              className="inline-flex min-h-[44px] shrink-0 items-center justify-center whitespace-nowrap rounded-lg px-2 text-xs font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle sm:px-3 sm:text-sm dark:text-night-ink dark:hover:bg-night-elevated"
            >
              Sign in
            </Link>
            <Link
              to="/register"
              className="inline-flex min-h-[44px] shrink-0 items-center justify-center whitespace-nowrap rounded-lg bg-ink px-2.5 text-xs font-medium text-white transition-colors duration-150 hover:bg-ink-hover sm:px-4 sm:text-sm dark:bg-night-ink dark:text-ink dark:hover:bg-white"
            >
              Try the demo
            </Link>
          </nav>
        </div>
      </header>

      <main id="main-content" tabIndex={-1} className="flex-1 pb-16 focus:outline-none">
        {children}
      </main>

      <FeedbackWidget />
    </div>
  );
}

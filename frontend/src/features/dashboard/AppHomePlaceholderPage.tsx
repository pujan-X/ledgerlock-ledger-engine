import { ShieldCheck, Wallet } from 'lucide-react';
import { Badge } from '../../components/ui/Badge';
import { Card } from '../../components/ui/Card';
import { useAuth } from '../auth/authContextValue';

export function AppHomePlaceholderPage() {
  const { user, isAdmin } = useAuth();

  return (
    <div className="mx-auto max-w-4xl space-y-6 px-4 py-10 sm:px-6">
      <Card glow className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-emerald-600 dark:text-emerald-400">
              Signed in session active
            </p>
            <h1 className="mt-1 text-2xl font-bold text-slate-900 dark:text-white">
              Hello, {user?.fullName}
            </h1>
          </div>
          <Badge tone={isAdmin ? 'teal' : 'emerald'}>
            {isAdmin ? 'ADMIN ROLE' : 'CUSTOMER ROLE'}
          </Badge>
        </div>
        <p className="text-sm text-slate-600 dark:text-slate-300">
          Phase 1 authentication, rotating refresh tokens, and typed OpenAPI client are active for{' '}
          <span className="font-mono text-slate-900 dark:text-slate-100">{user?.email}</span>.
        </p>

        <div className="grid gap-4 pt-2 sm:grid-cols-2">
          <div className="rounded-xl border border-slate-200 bg-slate-50 p-4 dark:border-slate-800 dark:bg-slate-900/60">
            <div className="flex items-center gap-2 text-sm font-semibold text-slate-900 dark:text-white">
              <Wallet className="h-4 w-4 text-emerald-500" aria-hidden="true" />
              <span>Phase 2 &amp; 3 Workspace</span>
            </div>
            <p className="mt-1 text-xs text-slate-600 dark:text-slate-400">
              Wallets, test deposits, confirmed transfers, Retry Demo, statements, and double-entry
              receipts arrive in Phases 2 and 3.
            </p>
          </div>
          {isAdmin && (
            <div className="rounded-xl border border-teal-500/30 bg-teal-500/10 p-4">
              <div className="flex items-center gap-2 text-sm font-semibold text-teal-900 dark:text-teal-200">
                <ShieldCheck className="h-4 w-4 text-teal-500" aria-hidden="true" />
                <span>Admin Access Enabled</span>
              </div>
              <p className="mt-1 text-xs text-teal-800 dark:text-teal-300">
                Integrity Check (reconciliation) and Audit Log pages will unlock here for your admin
                role.
              </p>
            </div>
          )}
        </div>
      </Card>
    </div>
  );
}

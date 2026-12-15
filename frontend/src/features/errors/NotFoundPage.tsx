import { Link } from 'react-router-dom';
import { Card } from '../../components/ui/Card';
import { useAuth } from '../auth/authContextValue';

export function NotFoundPage() {
  const { isAuthenticated } = useAuth();

  return (
    <div className="mx-auto max-w-md px-4 py-14 sm:px-6">
      <Card className="space-y-4">
        <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
          404 · Page not found
        </p>
        <h1 className="text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
          We could not find that page
        </h1>
        <p className="text-sm text-paper-muted dark:text-charcoal-muted">
          Check the web address or return to your LedgerLock workspace.
        </p>
        <div>
          <Link
            to={isAuthenticated ? '/app' : '/'}
            className="inline-flex min-h-[44px] items-center justify-center rounded-md bg-ledger px-4 text-sm font-medium text-white transition-colors hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
          >
            {isAuthenticated ? 'Back to dashboard' : 'Back to home'}
          </Link>
        </div>
      </Card>
    </div>
  );
}

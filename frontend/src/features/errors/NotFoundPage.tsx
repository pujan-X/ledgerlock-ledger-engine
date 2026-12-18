import { Link } from 'react-router-dom';
import { Card } from '../../components/ui/Card';
import { useAuth } from '../auth/authContextValue';

export function NotFoundPage() {
  const { isAuthenticated } = useAuth();

  return (
    <div className="mx-auto max-w-md px-4 py-14 sm:px-6">
      <Card className="space-y-4">
        <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
          404 · Page not found
        </p>
        <h1 className="font-serif text-2xl font-semibold tracking-tight text-ink dark:text-night-ink">
          We could not find that page
        </h1>
        <p className="text-sm text-ink-muted dark:text-night-muted">
          Check the web address or return to your LedgerLock workspace.
        </p>
        <div>
          <Link
            to={isAuthenticated ? '/app' : '/'}
            className="inline-flex min-h-[44px] items-center justify-center rounded-lg bg-ink px-4 text-sm font-medium text-white transition-colors duration-150 hover:bg-ink-hover dark:bg-night-ink dark:text-ink dark:hover:bg-white"
          >
            {isAuthenticated ? 'Back to dashboard' : 'Back to home'}
          </Link>
        </div>
      </Card>
    </div>
  );
}

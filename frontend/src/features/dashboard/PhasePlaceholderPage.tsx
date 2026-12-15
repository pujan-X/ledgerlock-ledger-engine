import { Link } from 'react-router-dom';
import { useEffect } from 'react';
import { Card } from '../../components/ui/Card';
import { useAuth } from '../auth/authContextValue';
import { useQuickTour } from '../dashboard/quickTourStorage';

interface PhasePlaceholderPageProps {
  section: 'Statements' | 'Admin';
}

export function PhasePlaceholderPage({ section }: PhasePlaceholderPageProps) {
  const { user, isAdmin } = useAuth();
  const { markViewedStatement } = useQuickTour(user?.id);

  useEffect(() => {
    if (section === 'Statements') {
      markViewedStatement();
    }
  }, [section, markViewedStatement]);

  return (
    <div className="mx-auto max-w-4xl space-y-6 px-4 py-8 sm:px-6">
      <div className="border-b border-paper-border pb-4 dark:border-charcoal-border">
        <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
          Phase 3 preview
        </p>
        <h1 className="mt-1 text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
          {section}
        </h1>
      </div>

      <Card className="space-y-4">
        {section === 'Statements' ? (
          <>
            <h2 className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
              Paginated statements &amp; double-entry receipts arrive in Phase 3
            </h2>
            <p className="text-sm text-paper-muted dark:text-charcoal-muted">
              Each wallet&apos;s chronological statement (`Date`, `Description`, `Money out`, `Money
              in`, `Balance`) and side-by-side double-entry transaction detail view will open here
              next.
            </p>
          </>
        ) : isAdmin ? (
          <>
            <h2 className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
              Integrity Check &amp; Audit Log arrive in Phase 3
            </h2>
            <p className="text-sm text-paper-muted dark:text-charcoal-muted">
              Admin reconciliation (`POST /api/v1/admin/reconciliation/run`) and filterable audit
              log viewer will open here next.
            </p>
          </>
        ) : (
          <p className="text-sm text-paper-muted dark:text-charcoal-muted">
            Admin tools are available only to users with the ADMIN role.
          </p>
        )}

        <div>
          <Link
            to="/app"
            className="inline-flex min-h-[44px] items-center justify-center rounded-md border border-paper-border bg-white px-4 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
          >
            Back to dashboard
          </Link>
        </div>
      </Card>
    </div>
  );
}

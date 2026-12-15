import { Component, type ReactNode } from 'react';
import { Button } from '../ui/Button';
import { Card } from '../ui/Card';

interface ErrorBoundaryProps {
  children: ReactNode;
}

interface ErrorBoundaryState {
  hasError: boolean;
}

export class ErrorBoundary extends Component<ErrorBoundaryProps, ErrorBoundaryState> {
  override state: ErrorBoundaryState = {
    hasError: false,
  };

  static getDerivedStateFromError(): ErrorBoundaryState {
    return { hasError: true };
  }

  override componentDidCatch(): void {
    // Intentionally never render or expose stack traces in the UI.
  }

  private handleReset = () => {
    this.setState({ hasError: false });
  };

  override render() {
    if (this.state.hasError) {
      return (
        <div className="flex min-h-screen items-center justify-center bg-paper px-4 py-12 text-paper-ink dark:bg-charcoal dark:text-charcoal-ink">
          <Card className="w-full max-w-md space-y-4">
            <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
              Display error
            </p>
            <h1 className="text-lg font-semibold text-paper-ink dark:text-charcoal-ink">
              Something went wrong displaying this view
            </h1>
            <p className="text-sm text-paper-muted dark:text-charcoal-muted">
              Your session and ledger records are safe on the server. Try reloading or returning to
              the home screen.
            </p>
            <div className="flex flex-wrap gap-2.5 pt-1">
              <Button onClick={this.handleReset}>Try again</Button>
              <a
                href="/"
                className="inline-flex min-h-[44px] items-center rounded-md border border-paper-border bg-white px-4 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
              >
                Return home
              </a>
            </div>
          </Card>
        </div>
      );
    }

    return this.props.children;
  }
}

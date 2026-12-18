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
        <div className="flex min-h-screen items-center justify-center bg-paper px-4 py-12 text-ink dark:bg-night dark:text-night-ink">
          <Card className="w-full max-w-md space-y-4">
            <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
              Display error
            </p>
            <h1 className="font-serif text-xl font-semibold text-ink dark:text-night-ink">
              Something went wrong displaying this view
            </h1>
            <p className="text-sm text-ink-muted dark:text-night-muted">
              Your session and ledger records are safe on the server. Try reloading or returning to
              the home screen.
            </p>
            <div className="flex flex-wrap gap-2.5 pt-1">
              <Button onClick={this.handleReset}>Try again</Button>
              <a
                href="/"
                className="inline-flex min-h-[44px] items-center rounded-lg border border-paper-border bg-paper-card px-4 text-sm font-medium text-ink transition-colors duration-150 hover:bg-paper-subtle dark:border-night-border dark:bg-night-surface dark:text-night-ink dark:hover:bg-night-elevated"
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

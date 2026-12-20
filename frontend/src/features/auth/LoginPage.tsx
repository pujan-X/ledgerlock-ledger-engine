import { zodResolver } from '@hookform/resolvers/zod';
import { Clock, Eye, EyeOff, Info } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useLocation, useNavigate } from 'react-router';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Input } from '../../components/ui/Input';
import { useToast } from '../../components/ui/toastContext';
import { AuthBrandPanel } from './AuthBrandPanel';
import { useAuth } from './authContextValue';
import { loginSchema, type LoginFormValues } from './authSchemas';

interface LocationState {
  from?: {
    pathname?: string;
    search?: string;
  };
}

export function LoginPage() {
  const { login, sessionExpiredNotice, clearSessionExpiredNotice } = useAuth();
  const { pushToast } = useToast();
  const navigate = useNavigate();
  const location = useLocation();
  const state = (location.state as LocationState | null) ?? null;

  const [showPassword, setShowPassword] = useState(false);
  const [apiError, setApiError] = useState<LedgerApiError | null>(null);
  const [retryCountdown, setRetryCountdown] = useState(0);

  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<LoginFormValues>({
    resolver: zodResolver(loginSchema),
    defaultValues: {
      email: '',
      password: '',
    },
  });

  useEffect(() => {
    if (retryCountdown <= 0) {
      return;
    }
    const timer = window.setInterval(() => {
      setRetryCountdown((prev) => (prev > 1 ? prev - 1 : 0));
    }, 1000);
    return () => {
      window.clearInterval(timer);
    };
  }, [retryCountdown]);

  const onSubmit = async (values: LoginFormValues) => {
    setApiError(null);
    clearSessionExpiredNotice();
    try {
      const signedInUser = await login(values);
      pushToast({
        tone: 'success',
        title: `Welcome back, ${signedInUser.fullName ?? 'Customer'}`,
      });
      const targetPath = state?.from?.pathname
        ? `${state.from.pathname}${state.from.search ?? ''}`
        : '/app';
      void navigate(targetPath, { replace: true });
    } catch (err) {
      if (err instanceof LedgerApiError) {
        setApiError(err);
        if (err.code === 'RATE_LIMITED' && err.retryAfterSeconds) {
          setRetryCountdown(err.retryAfterSeconds);
        }
      } else {
        setApiError(
          new LedgerApiError({
            status: 0,
            code: 'UNKNOWN_ERROR',
            title: 'Unexpected Error',
            detail: 'Could not sign in.',
            friendlyMessage: 'Could not sign in. Please try again.',
          }),
        );
      }
    }
  };

  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:px-6 lg:py-12">
      <div className="grid gap-8 lg:grid-cols-2 lg:items-stretch">
        <Card className="flex flex-col justify-between">
          <div>
            <div className="mb-6 space-y-2">
              <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
                Account access
              </p>
              <h1 className="font-serif text-2xl font-semibold tracking-tight text-ink sm:text-3xl dark:text-night-ink">
                Sign in to LedgerLock
              </h1>
              <p className="text-sm text-ink-muted dark:text-night-muted">
                Open your test wallets, ledger statements, and retry verification tools.
              </p>
              <div className="flex items-start gap-2 rounded-lg border border-paper-border bg-paper px-3 py-2.5 text-xs text-ink-muted dark:border-night-border dark:bg-night dark:text-night-muted">
                <Info
                  className="mt-0.5 h-3.5 w-3.5 shrink-0"
                  strokeWidth={1.5}
                  aria-hidden="true"
                />
                <span>Use a throwaway email and password. Demo only.</span>
              </div>
            </div>

            {sessionExpiredNotice && !apiError && (
              <div
                role="status"
                aria-live="polite"
                className="mb-4 flex items-start gap-2 rounded-lg border border-brass/30 bg-brass-soft p-3 text-sm text-ink dark:border-brass-dark/40 dark:bg-amber-950/30 dark:text-night-ink"
              >
                <Clock
                  className="mt-0.5 h-4 w-4 shrink-0 text-brass-ink dark:text-brass-dark"
                  strokeWidth={1.5}
                  aria-hidden="true"
                />
                <span>{sessionExpiredNotice}</span>
              </div>
            )}

            <form onSubmit={(e) => void handleSubmit(onSubmit)(e)} className="space-y-4" noValidate>
              <ApiErrorAlert error={apiError} retryCountdown={retryCountdown} />

              <Input
                label="Email"
                type="email"
                autoComplete="email"
                placeholder="alice.demo@example.com"
                error={errors.email?.message}
                {...register('email')}
              />

              <Input
                label="Password"
                type={showPassword ? 'text' : 'password'}
                autoComplete="current-password"
                placeholder="Enter your password"
                error={errors.password?.message}
                rightAdornment={
                  <button
                    type="button"
                    onClick={() => {
                      setShowPassword((prev) => !prev);
                    }}
                    aria-label={showPassword ? 'Hide password' : 'Show password'}
                    className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-lg text-ink-muted hover:text-ink dark:text-night-muted dark:hover:text-night-ink"
                  >
                    {showPassword ? (
                      <EyeOff className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                    ) : (
                      <Eye className="h-4 w-4" strokeWidth={1.5} aria-hidden="true" />
                    )}
                  </button>
                }
                {...register('password')}
              />

              <Button
                type="submit"
                loading={isSubmitting}
                disabled={retryCountdown > 0}
                className="w-full"
              >
                {retryCountdown > 0 ? `Try again in ${retryCountdown}s` : 'Sign in'}
              </Button>
            </form>
          </div>

          <p className="mt-6 border-t border-paper-hairline pt-4 text-center text-sm text-ink-muted dark:border-night-border dark:text-night-muted">
            New to the demo?{' '}
            <Link
              to="/register"
              className="font-medium text-brass-ink hover:underline dark:text-brass-dark"
            >
              Create a demo account
            </Link>
          </p>
        </Card>

        <AuthBrandPanel />
      </div>
    </div>
  );
}

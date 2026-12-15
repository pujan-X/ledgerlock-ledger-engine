import { zodResolver } from '@hookform/resolvers/zod';
import { Clock, Eye, EyeOff, Info } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Input } from '../../components/ui/Input';
import { useToast } from '../../components/ui/toastContext';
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
        title: `Welcome back, ${signedInUser.fullName}`,
      });
      const targetPath = state?.from?.pathname
        ? `${state.from.pathname}${state.from.search ?? ''}`
        : '/app';
      navigate(targetPath, { replace: true });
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
    <div className="mx-auto max-w-md px-4 py-10 sm:px-6">
      <Card>
        <div className="mb-5 space-y-2">
          <h1 className="text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
            Sign in to LedgerLock
          </h1>
          <p className="text-sm text-paper-muted dark:text-charcoal-muted">
            Access your test wallets, ledger statements, and retry verification tools.
          </p>
          <div className="flex items-start gap-2 rounded-md border border-paper-border bg-paper px-3 py-2.5 text-xs text-paper-muted dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-muted">
            <Info className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            <span>Use a throwaway email and password. Demo only.</span>
          </div>
        </div>

        {sessionExpiredNotice && !apiError && (
          <div
            role="status"
            aria-live="polite"
            className="mb-4 flex items-start gap-2 rounded-md border border-amber-700/25 bg-amber-50 p-3 text-sm text-amber-950 dark:border-amber-800/60 dark:bg-amber-950/30 dark:text-amber-200"
          >
            <Clock
              className="mt-0.5 h-4 w-4 shrink-0 text-amber-700 dark:text-amber-400"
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
                className="inline-flex min-h-[38px] min-w-[38px] items-center justify-center rounded-md text-paper-muted hover:text-paper-ink dark:text-charcoal-muted dark:hover:text-charcoal-ink"
              >
                {showPassword ? (
                  <EyeOff className="h-4 w-4" aria-hidden="true" />
                ) : (
                  <Eye className="h-4 w-4" aria-hidden="true" />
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

          <p className="text-center text-sm text-paper-muted dark:text-charcoal-muted">
            New to the demo?{' '}
            <Link
              to="/register"
              className="font-medium text-ledger hover:underline dark:text-emerald-400"
            >
              Create a demo account
            </Link>
          </p>
        </form>
      </Card>
    </div>
  );
}

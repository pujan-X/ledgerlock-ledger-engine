import { zodResolver } from '@hookform/resolvers/zod';
import { AlertCircle, ChevronDown, Clock, Eye, EyeOff, Info } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { LedgerApiError } from '../../api/errors';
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
    <div className="mx-auto max-w-md px-4 py-12 sm:px-6">
      <Card glow>
        <div className="mb-6 space-y-2">
          <h1 className="text-2xl font-bold tracking-tight text-slate-900 dark:text-white">
            Sign in to LedgerLock
          </h1>
          <p className="text-sm text-slate-600 dark:text-slate-300">
            Access your demo wallets, ledger statements, and retry proof tools.
          </p>
          <div className="flex items-start gap-2 rounded-xl border border-teal-500/25 bg-teal-500/10 p-3 text-xs text-teal-900 dark:text-teal-200">
            <Info className="mt-0.5 h-4 w-4 shrink-0 text-teal-500" aria-hidden="true" />
            <span>Use a throwaway email and password. Demo only.</span>
          </div>
        </div>

        {sessionExpiredNotice && !apiError && (
          <div
            role="status"
            aria-live="polite"
            className="mb-4 flex items-start gap-2.5 rounded-xl border border-amber-500/35 bg-amber-500/10 p-3.5 text-sm text-amber-950 dark:text-amber-200"
          >
            <Clock className="mt-0.5 h-4 w-4 shrink-0 text-amber-500" aria-hidden="true" />
            <span>{sessionExpiredNotice}</span>
          </div>
        )}

        <form onSubmit={(e) => void handleSubmit(onSubmit)(e)} className="space-y-4" noValidate>
          {apiError && (
            <div
              role="alert"
              className="rounded-xl border border-rose-500/40 bg-rose-500/10 p-3.5 text-sm text-rose-900 dark:text-rose-200"
            >
              <div className="flex items-start gap-2.5">
                <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-rose-500" aria-hidden="true" />
                <div className="min-w-0 flex-1">
                  <p className="font-medium">
                    {retryCountdown > 0
                      ? `Too many attempts, try again in ${retryCountdown}s.`
                      : apiError.friendlyMessage}
                  </p>
                  {apiError.code === 'UNAUTHORIZED' && (
                    <p className="mt-1 text-xs opacity-85">
                      For security, accounts lock for 15 minutes after 5 unsuccessful tries, and we
                      return the same response whether an email exists or not.
                    </p>
                  )}
                  {apiError.requestId && (
                    <details className="mt-2 text-xs opacity-85">
                      <summary className="inline-flex cursor-pointer items-center gap-1 font-medium">
                        <span>Technical details</span>
                        <ChevronDown className="h-3 w-3" aria-hidden="true" />
                      </summary>
                      <div className="mt-1.5 space-y-0.5 font-mono">
                        <p>code: {apiError.code}</p>
                        <p>requestId: {apiError.requestId}</p>
                      </div>
                    </details>
                  )}
                </div>
              </div>
            </div>
          )}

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
                className="inline-flex min-h-[38px] min-w-[38px] items-center justify-center rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100"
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

          <p className="text-center text-sm text-slate-600 dark:text-slate-400">
            New to the demo?{' '}
            <Link
              to="/register"
              className="font-semibold text-emerald-600 hover:underline dark:text-emerald-400"
            >
              Create a demo account
            </Link>
          </p>
        </form>
      </Card>
    </div>
  );
}

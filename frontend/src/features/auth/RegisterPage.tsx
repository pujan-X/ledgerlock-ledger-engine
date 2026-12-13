import { zodResolver } from '@hookform/resolvers/zod';
import { AlertCircle, CheckCircle2, ChevronDown, Eye, EyeOff, Info } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link } from 'react-router-dom';
import { LedgerApiError } from '../../api/errors';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Input } from '../../components/ui/Input';
import { useToast } from '../../components/ui/toastContext';
import { PasswordChecklist } from './PasswordChecklist';
import { useAuth } from './authContextValue';
import { registerSchema, type RegisterFormValues } from './authSchemas';

export function RegisterPage() {
  const { register: registerUser } = useAuth();
  const { pushToast } = useToast();
  const [showPassword, setShowPassword] = useState(false);
  const [submittedNotice, setSubmittedNotice] = useState<string | null>(null);
  const [apiError, setApiError] = useState<LedgerApiError | null>(null);
  const [retryCountdown, setRetryCountdown] = useState(0);

  const {
    register,
    handleSubmit,
    watch,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<RegisterFormValues>({
    resolver: zodResolver(registerSchema),
    mode: 'onChange',
    defaultValues: {
      fullName: '',
      email: '',
      password: '',
    },
  });

  const watchedEmail = watch('email');
  const watchedPassword = watch('password');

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

  const onSubmit = async (values: RegisterFormValues) => {
    setApiError(null);
    try {
      const response = await registerUser(values);
      setSubmittedNotice(response.message);
      pushToast({
        tone: 'info',
        title: 'Registration submitted, now sign in.',
        description: response.message,
      });
    } catch (err) {
      if (err instanceof LedgerApiError) {
        setApiError(err);
        if (err.code === 'RATE_LIMITED' && err.retryAfterSeconds) {
          setRetryCountdown(err.retryAfterSeconds);
        }
        if (err.fieldErrors) {
          for (const [field, msg] of Object.entries(err.fieldErrors)) {
            if (field === 'fullName' || field === 'email' || field === 'password') {
              setError(field, { message: msg });
            }
          }
        }
      } else {
        setApiError(
          new LedgerApiError({
            status: 0,
            code: 'UNKNOWN_ERROR',
            title: 'Unexpected Error',
            detail: 'Could not submit registration.',
            friendlyMessage: 'Could not submit registration. Please try again.',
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
            Create your demo account
          </h1>
          <p className="text-sm text-slate-600 dark:text-slate-300">
            Start exploring double-entry wallets with fake test money.
          </p>
          <div className="flex items-start gap-2 rounded-xl border border-teal-500/25 bg-teal-500/10 p-3 text-xs text-teal-900 dark:text-teal-200">
            <Info className="mt-0.5 h-4 w-4 shrink-0 text-teal-500" aria-hidden="true" />
            <span>Use a throwaway email and password. Demo only.</span>
          </div>
        </div>

        {submittedNotice ? (
          <div
            role="status"
            aria-live="polite"
            className="space-y-4 rounded-2xl border border-emerald-500/30 bg-emerald-500/10 p-5"
          >
            <div className="flex items-start gap-3">
              <CheckCircle2
                className="mt-0.5 h-5 w-5 shrink-0 text-emerald-500"
                aria-hidden="true"
              />
              <div>
                <h2 className="text-base font-semibold text-slate-900 dark:text-white">
                  Registration submitted, now sign in.
                </h2>
                <p className="mt-1 text-sm text-slate-700 dark:text-slate-300">{submittedNotice}</p>
                <p className="mt-2 text-xs text-slate-500 dark:text-slate-400">
                  To protect privacy, we never confirm whether an email was already registered.
                </p>
              </div>
            </div>
            <Link
              to="/login"
              className="inline-flex min-h-[44px] w-full items-center justify-center rounded-xl bg-emerald-500 px-5 py-2.5 text-sm font-semibold text-slate-950 transition-colors hover:bg-emerald-400"
            >
              Go to sign in
            </Link>
          </div>
        ) : (
          <form onSubmit={(e) => void handleSubmit(onSubmit)(e)} className="space-y-4" noValidate>
            {apiError && (
              <div
                role="alert"
                className="rounded-xl border border-rose-500/40 bg-rose-500/10 p-3.5 text-sm text-rose-900 dark:text-rose-200"
              >
                <div className="flex items-start gap-2.5">
                  <AlertCircle
                    className="mt-0.5 h-4 w-4 shrink-0 text-rose-500"
                    aria-hidden="true"
                  />
                  <div className="min-w-0 flex-1">
                    <p className="font-medium">
                      {retryCountdown > 0
                        ? `Too many attempts, try again in ${retryCountdown}s.`
                        : apiError.friendlyMessage}
                    </p>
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
              label="Display name"
              type="text"
              autoComplete="name"
              placeholder="Alice Morgan"
              error={errors.fullName?.message}
              {...register('fullName')}
            />

            <Input
              label="Throwaway email"
              type="email"
              autoComplete="email"
              placeholder="alice.demo@example.com"
              error={errors.email?.message}
              {...register('email')}
            />

            <Input
              label="Password"
              type={showPassword ? 'text' : 'password'}
              autoComplete="new-password"
              placeholder="At least 12 characters"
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

            <PasswordChecklist password={watchedPassword} email={watchedEmail} />

            <Button
              type="submit"
              loading={isSubmitting}
              disabled={retryCountdown > 0}
              className="w-full"
            >
              {retryCountdown > 0 ? `Try again in ${retryCountdown}s` : 'Submit registration'}
            </Button>

            <p className="text-center text-sm text-slate-600 dark:text-slate-400">
              Already have a demo account?{' '}
              <Link
                to="/login"
                className="font-semibold text-emerald-600 hover:underline dark:text-emerald-400"
              >
                Sign in
              </Link>
            </p>
          </form>
        )}
      </Card>
    </div>
  );
}

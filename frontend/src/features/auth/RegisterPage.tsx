import { zodResolver } from '@hookform/resolvers/zod';
import { Check, Eye, EyeOff, Info } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link } from 'react-router-dom';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Input } from '../../components/ui/Input';
import { useToast } from '../../components/ui/toastContext';
import { AuthBrandPanel } from './AuthBrandPanel';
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
      setSubmittedNotice(
        response.message ??
          'If the provided email is eligible, registration has been completed. Please sign in.',
      );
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
    <div className="mx-auto max-w-5xl px-4 py-8 sm:px-6 lg:py-12">
      <div className="grid gap-8 lg:grid-cols-2 lg:items-stretch">
        <Card className="flex flex-col justify-between">
          <div>
            <div className="mb-6 space-y-2">
              <p className="text-[11px] font-medium uppercase tracking-[0.08em] text-ink-muted dark:text-night-muted">
                Open a demo login
              </p>
              <h1 className="font-serif text-2xl font-semibold tracking-tight text-ink sm:text-3xl dark:text-night-ink">
                Create a demo account
              </h1>
              <p className="text-sm text-ink-muted dark:text-night-muted">
                Explore double-entry wallets, deposits, and transfers using fake test funds.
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

            {submittedNotice ? (
              <div
                role="status"
                aria-live="polite"
                className="space-y-4 rounded-lg border border-green-800/25 bg-balanced-soft p-4 dark:border-emerald-800/60 dark:bg-emerald-950/30"
              >
                <div className="flex items-start gap-2.5">
                  <Check
                    className="mt-0.5 h-4 w-4 shrink-0 text-balanced dark:text-emerald-400"
                    strokeWidth={1.5}
                    aria-hidden="true"
                  />
                  <div>
                    <h2 className="text-sm font-semibold text-ink dark:text-night-ink">
                      Registration submitted, now sign in.
                    </h2>
                    <p className="mt-1 text-sm text-ink-muted dark:text-night-muted">
                      {submittedNotice}
                    </p>
                    <p className="mt-2 text-xs text-ink-muted dark:text-night-muted">
                      To protect privacy, we never confirm whether an email was already registered.
                    </p>
                  </div>
                </div>
                <Link
                  to="/login"
                  className="inline-flex min-h-[44px] w-full items-center justify-center rounded-lg bg-ink px-4 py-2 text-sm font-medium text-white transition-colors duration-150 hover:bg-ink-hover dark:bg-night-ink dark:text-ink dark:hover:bg-white"
                >
                  Go to sign in
                </Link>
              </div>
            ) : (
              <form
                onSubmit={(e) => void handleSubmit(onSubmit)(e)}
                className="space-y-4"
                noValidate
              >
                <ApiErrorAlert error={apiError} retryCountdown={retryCountdown} />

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

                <PasswordChecklist password={watchedPassword} email={watchedEmail} />

                <Button
                  type="submit"
                  loading={isSubmitting}
                  disabled={retryCountdown > 0}
                  className="w-full"
                >
                  {retryCountdown > 0 ? `Try again in ${retryCountdown}s` : 'Submit registration'}
                </Button>
              </form>
            )}
          </div>

          <p className="mt-6 border-t border-paper-hairline pt-4 text-center text-sm text-ink-muted dark:border-night-border dark:text-night-muted">
            Already have a demo account?{' '}
            <Link
              to="/login"
              className="font-medium text-brass-ink hover:underline dark:text-brass-dark"
            >
              Sign in
            </Link>
          </p>
        </Card>

        <AuthBrandPanel />
      </div>
    </div>
  );
}

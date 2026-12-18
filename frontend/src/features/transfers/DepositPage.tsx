import { zodResolver } from '@hookform/resolvers/zod';
import { useQueryClient } from '@tanstack/react-query';
import { Check, Info, RefreshCw } from 'lucide-react';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useSearchParams } from 'react-router-dom';
import { z } from 'zod';
import {
  apiClient,
  type AccountResponse,
  type IdempotentMutationResult,
  type TransactionResponse,
} from '../../api/client';
import { LedgerApiError } from '../../api/errors';
import { generateIdempotencyKey } from '../../api/idempotency';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Badge } from '../../components/ui/Badge';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { Input } from '../../components/ui/Input';
import { Select } from '../../components/ui/Select';
import { Skeleton } from '../../components/ui/Skeleton';
import { Tooltip } from '../../components/ui/Tooltip';
import { useToast } from '../../components/ui/toastContext';
import {
  MAX_DEPOSIT_DISPLAY,
  MAX_DEPOSIT_MINOR_UNITS,
  UI_AMOUNT_REGEX,
  formatCurrencyDisplay,
  normalizeAmountString,
  parsePositiveMinorUnits,
} from '../../lib/money';
import { splitOwnedAndSystemAccounts, useAccountsQuery } from '../accounts/useAccountsQuery';
import { useAuth } from '../auth/authContextValue';
import { useQuickTour } from '../dashboard/quickTourStorage';

const depositSchema = z.object({
  accountId: z.string().min(1, 'Pick a wallet to fund.'),
  amount: z
    .string()
    .trim()
    .refine(
      (val) =>
        UI_AMOUNT_REGEX.test(val) && parsePositiveMinorUnits(val, MAX_DEPOSIT_MINOR_UNITS) !== null,
      `Enter a positive amount up to ${MAX_DEPOSIT_DISPLAY} (max 2 decimal places).`,
    ),
  description: z.string().max(500, 'Description must be 500 characters or fewer.').optional(),
  reference: z.string().max(128, 'Reference must be 128 characters or fewer.').optional(),
});

type DepositFormValues = z.infer<typeof depositSchema>;

interface DepositSuccessState {
  result: IdempotentMutationResult<TransactionResponse>;
  account: AccountResponse;
  amount: string;
  idempotencyKey: string;
}

export function DepositPage() {
  const { user } = useAuth();
  const { pushToast } = useToast();
  const queryClient = useQueryClient();
  const [searchParams] = useSearchParams();
  const preselectedAccountId = searchParams.get('accountId') ?? '';

  const accountsQuery = useAccountsQuery();
  const { ownedWallets } = splitOwnedAndSystemAccounts(accountsQuery.data?.content ?? [], user?.id);
  const activeWallets = useMemo(
    () => ownedWallets.filter((w) => w.status === 'ACTIVE' && Boolean(w.id)),
    [ownedWallets],
  );
  const { markDeposited } = useQuickTour(user?.id, ownedWallets);

  const inFlightRef = useRef(false);
  const [submitting, setSubmitting] = useState(false);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [apiError, setApiError] = useState<LedgerApiError | null>(null);
  const [retryCountdown, setRetryCountdown] = useState(0);
  const [success, setSuccess] = useState<DepositSuccessState | null>(null);

  const {
    register,
    handleSubmit,
    watch,
    setValue,
    reset,
    formState: { errors },
  } = useForm<DepositFormValues>({
    resolver: zodResolver(depositSchema),
    defaultValues: {
      accountId: preselectedAccountId,
      amount: '500.00',
      description: 'Test deposit',
      reference: '',
    },
  });

  const selectedAccountId = watch('accountId');
  const watchedAmount = watch('amount');
  const watchedDescription = watch('description') ?? '';
  const watchedReference = watch('reference') ?? '';

  // Ensure default wallet selection when accounts finish loading
  useEffect(() => {
    if (activeWallets.length === 0) {
      return;
    }
    const matchesCurrent = activeWallets.some((w) => w.id === selectedAccountId);
    if (!matchesCurrent) {
      const target = activeWallets.find((w) => w.id === preselectedAccountId) ?? activeWallets[0];
      if (target?.id) {
        setValue('accountId', target.id);
      }
    }
  }, [activeWallets, selectedAccountId, preselectedAccountId, setValue]);

  // Preserve the exact same Idempotency-Key across retries of the identical intent,
  // and generate a fresh key whenever the user changes inputs.
  const intentSignature = `${selectedAccountId}|${watchedAmount.trim()}|${watchedDescription.trim()}|${watchedReference.trim()}`;
  const lastSignatureRef = useRef<string>(intentSignature);
  const intentKeyRef = useRef<string>(generateIdempotencyKey('dep'));
  if (lastSignatureRef.current !== intentSignature) {
    lastSignatureRef.current = intentSignature;
    intentKeyRef.current = generateIdempotencyKey('dep');
  }
  const currentIdempotencyKey = intentKeyRef.current;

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

  const selectedWallet = activeWallets.find((w) => w.id === selectedAccountId);

  const onSubmit = async (values: DepositFormValues) => {
    if (inFlightRef.current || submitting) {
      return;
    }
    const normalizedAmount = normalizeAmountString(values.amount, MAX_DEPOSIT_MINOR_UNITS);
    if (!normalizedAmount) {
      return;
    }
    const targetWallet = activeWallets.find((w) => w.id === values.accountId);
    if (!targetWallet?.id) {
      return;
    }

    inFlightRef.current = true;
    setSubmitting(true);
    setApiError(null);
    setConflictNotice(null);

    try {
      const idempotencyKey = intentKeyRef.current;
      const result = await apiClient.deposit(
        {
          accountId: targetWallet.id,
          amount: normalizedAmount,
          description: values.description?.trim() || undefined,
          reference: values.reference?.trim() || undefined,
        },
        idempotencyKey,
        (attempt, waitSeconds) => {
          setConflictNotice(
            `This request is still finishing on the server. Retrying automatically (attempt ${attempt}, waiting ${waitSeconds}s)...`,
          );
        },
      );

      markDeposited();
      await queryClient.invalidateQueries({ queryKey: ['accounts', user?.id ?? 'anon'] });
      setSuccess({
        result,
        account: targetWallet,
        amount: normalizedAmount,
        idempotencyKey,
      });

      if (result.replayed) {
        pushToast({
          tone: 'info',
          title: 'This request was already processed, so you were not charged twice.',
        });
      } else {
        pushToast({
          tone: 'success',
          title: 'Test money added',
          description: `${formatCurrencyDisplay(normalizedAmount, targetWallet.currency ?? 'USD')} credited to ${targetWallet.name ?? 'wallet'}.`,
        });
      }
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
            detail: 'Could not complete test deposit.',
            friendlyMessage: 'Could not complete test deposit. You can safely try again.',
          }),
        );
      }
    } finally {
      setConflictNotice(null);
      setSubmitting(false);
      inFlightRef.current = false;
    }
  };

  const handleStartNew = () => {
    intentKeyRef.current = generateIdempotencyKey('dep');
    lastSignatureRef.current = '';
    setSuccess(null);
    setApiError(null);
    reset({
      accountId: selectedWallet?.id ?? activeWallets[0]?.id ?? '',
      amount: '500.00',
      description: 'Test deposit',
      reference: '',
    });
  };

  return (
    <div className="mx-auto max-w-2xl space-y-6 px-4 py-8 sm:px-6">
      <div className="border-b border-paper-border pb-4 dark:border-charcoal-border">
        <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
          Fake funding
        </p>
        <h1 className="mt-1 text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
          Add test money
        </h1>
        <p className="mt-1 text-sm text-paper-muted dark:text-charcoal-muted">
          Credits your selected wallet with fake test funds and debits the system settlement account
          so global balances stay at zero.
        </p>
      </div>

      {accountsQuery.isLoading ? (
        <Card className="space-y-4">
          <Skeleton className="h-10 w-full" />
          <Skeleton className="h-10 w-full" />
          <Skeleton className="h-10 w-40" />
        </Card>
      ) : accountsQuery.isError ? (
        <Card className="space-y-4">
          <ApiErrorAlert
            error={
              accountsQuery.error instanceof LedgerApiError
                ? accountsQuery.error
                : new LedgerApiError({
                    status: 0,
                    code: 'INTERNAL_ERROR',
                    title: 'Error',
                    detail: 'Could not load wallets.',
                    friendlyMessage: 'Could not load your wallets right now.',
                  })
            }
          />
          <Button
            variant="secondary"
            size="sm"
            onClick={() => void accountsQuery.refetch()}
            leftIcon={<RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
          >
            Retry
          </Button>
        </Card>
      ) : activeWallets.length === 0 ? (
        <Card className="space-y-4">
          <p className="text-sm text-paper-ink dark:text-charcoal-ink">
            You do not have an active wallet yet. Create a wallet on your dashboard first.
          </p>
          <Link
            to="/app"
            className="inline-flex min-h-[44px] items-center justify-center rounded-md bg-ledger px-4 text-sm font-medium text-white hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
          >
            Go to dashboard
          </Link>
        </Card>
      ) : success ? (
        <Card className="space-y-5">
          {success.result.replayed && (
            <div
              role="status"
              className="flex items-start gap-2 rounded-md border border-amber-700/25 bg-amber-50 p-3 text-sm text-amber-950 dark:border-amber-800/60 dark:bg-amber-950/30 dark:text-amber-200"
            >
              <RefreshCw className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              <span>This request was already processed, so you were not charged twice.</span>
            </div>
          )}

          <div className="flex items-start justify-between gap-3 border-b border-paper-hairline pb-4 dark:border-charcoal-border">
            <div className="flex items-start gap-2.5">
              <span className="mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-ledger-soft text-ledger dark:bg-emerald-950/60 dark:text-emerald-400">
                <Check className="h-4 w-4" aria-hidden="true" />
              </span>
              <div>
                <h2 className="text-base font-semibold text-paper-ink dark:text-charcoal-ink">
                  Test deposit recorded
                </h2>
                <p className="mt-0.5 font-mono text-sm text-ledger tabular-figures dark:text-emerald-400">
                  +{formatCurrencyDisplay(success.amount, success.account.currency ?? 'USD')} ·{' '}
                  {success.account.name}
                </p>
              </div>
            </div>
            <Badge tone="balanced">{success.result.data.status ?? 'POSTED'}</Badge>
          </div>

          <dl className="grid gap-3 rounded-md border border-paper-hairline bg-paper p-3.5 text-xs sm:grid-cols-2 dark:border-charcoal-border dark:bg-charcoal">
            <div>
              <dt className="text-paper-muted dark:text-charcoal-muted">Transaction ID</dt>
              <dd className="mt-0.5 break-all font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                {success.result.data.id}
              </dd>
            </div>
            <div>
              <dt className="text-paper-muted dark:text-charcoal-muted">Idempotency-Key</dt>
              <dd className="mt-0.5 break-all font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                {success.idempotencyKey}
              </dd>
            </div>
            <div>
              <dt className="text-paper-muted dark:text-charcoal-muted">Money out (Debit)</dt>
              <dd className="mt-0.5 font-mono text-paper-ink dark:text-charcoal-ink">
                System Settlement ({success.account.currency})
              </dd>
            </div>
            <div>
              <dt className="text-paper-muted dark:text-charcoal-muted">Money in (Credit)</dt>
              <dd className="mt-0.5 font-mono text-ledger dark:text-emerald-400">
                {success.account.name}
              </dd>
            </div>
          </dl>

          <div className="flex flex-wrap items-center gap-3">
            <Button onClick={handleStartNew}>Add more test money</Button>
            {success.result.data.id && (
              <Link
                to={`/app/transactions/${encodeURIComponent(success.result.data.id)}`}
                className="inline-flex min-h-[44px] items-center justify-center rounded-md border border-paper-border bg-white px-4 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
              >
                Inspect receipt
              </Link>
            )}
            <Link
              to="/app/transfer"
              className="inline-flex min-h-[44px] items-center justify-center rounded-md border border-paper-border bg-white px-4 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
            >
              Send money
            </Link>
            <Link
              to="/app"
              className="inline-flex min-h-[44px] items-center justify-center rounded-md px-3 text-sm font-medium text-paper-muted hover:text-paper-ink dark:text-charcoal-muted dark:hover:text-charcoal-ink"
            >
              Back to dashboard
            </Link>
          </div>
        </Card>
      ) : (
        <Card>
          <form onSubmit={(e) => void handleSubmit(onSubmit)(e)} className="space-y-4" noValidate>
            <div className="flex items-start gap-2 rounded-md border border-paper-border bg-paper px-3 py-2.5 text-xs text-paper-muted dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-muted">
              <Info className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              <span>
                Fake test money only. Maximum {MAX_DEPOSIT_DISPLAY} per deposit. Retrying a failed
                attempt reuses the same safety key below.
              </span>
            </div>

            {conflictNotice && (
              <div
                role="status"
                aria-live="polite"
                className="flex items-center gap-2 rounded-md border border-paper-border bg-paper-subtle px-3 py-2.5 text-xs text-paper-ink dark:border-charcoal-border dark:bg-charcoal-elevated dark:text-charcoal-ink"
              >
                <RefreshCw className="h-3.5 w-3.5 shrink-0 animate-spin" aria-hidden="true" />
                <span>{conflictNotice}</span>
              </div>
            )}

            <ApiErrorAlert error={apiError} retryCountdown={retryCountdown} />

            <Select
              label="Wallet"
              error={errors.accountId?.message}
              disabled={submitting}
              {...register('accountId')}
            >
              {activeWallets.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.name} ({w.currency}) · Balance:{' '}
                  {formatCurrencyDisplay(w.balance, w.currency ?? 'USD')}
                </option>
              ))}
            </Select>

            <Input
              label={`Amount${selectedWallet?.currency ? ` (${selectedWallet.currency})` : ''}`}
              type="text"
              inputMode="decimal"
              placeholder="500.00"
              hint={`Up to 2 decimal places. Cap per deposit: ${MAX_DEPOSIT_DISPLAY}.`}
              error={errors.amount?.message}
              disabled={submitting}
              {...register('amount')}
            />

            <Input
              label="Description (optional)"
              type="text"
              maxLength={500}
              placeholder="Test deposit"
              error={errors.description?.message}
              disabled={submitting}
              {...register('description')}
            />

            <Input
              label="Reference (optional)"
              type="text"
              maxLength={128}
              placeholder="DEMO-FUND-01"
              error={errors.reference?.message}
              disabled={submitting}
              {...register('reference')}
            />

            <div className="flex items-center justify-between gap-2 rounded-md border border-paper-hairline bg-paper px-3 py-2 text-xs dark:border-charcoal-border dark:bg-charcoal">
              <span className="flex items-center gap-1 text-paper-muted dark:text-charcoal-muted">
                <span>Idempotency-Key</span>
                <Tooltip
                  label="Idempotency-Key"
                  explanation="Generated once for this request. Retrying with the same inputs reuses this exact key so your deposit cannot be applied twice."
                />
              </span>
              <span className="truncate font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                {currentIdempotencyKey}
              </span>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
              <Link
                to="/app"
                className="inline-flex min-h-[44px] items-center rounded-md px-3 text-sm font-medium text-paper-muted hover:text-paper-ink dark:text-charcoal-muted dark:hover:text-charcoal-ink"
              >
                Cancel
              </Link>
              <Button
                type="submit"
                loading={submitting}
                disabled={submitting || retryCountdown > 0}
              >
                {retryCountdown > 0 ? `Try again in ${retryCountdown}s` : 'Add test money'}
              </Button>
            </div>
          </form>
        </Card>
      )}
    </div>
  );
}

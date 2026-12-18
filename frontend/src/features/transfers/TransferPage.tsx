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
  MAX_TRANSFER_MINOR_UNITS,
  UI_AMOUNT_REGEX,
  formatCurrencyDisplay,
  normalizeAmountString,
  parsePositiveMinorUnits,
} from '../../lib/money';
import { splitOwnedAndSystemAccounts, useAccountsQuery } from '../accounts/useAccountsQuery';
import { useAuth } from '../auth/authContextValue';
import { useQuickTour } from '../dashboard/quickTourStorage';

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const transferSchema = z
  .object({
    fromAccountId: z.string().min(1, 'Pick a source wallet.'),
    destinationMode: z.enum(['my_wallet', 'other_account']),
    toMyWalletId: z.string().optional(),
    toOtherAccountId: z.string().optional(),
    amount: z
      .string()
      .trim()
      .refine(
        (val) =>
          UI_AMOUNT_REGEX.test(val) &&
          parsePositiveMinorUnits(val, MAX_TRANSFER_MINOR_UNITS) !== null,
        'Enter a positive amount (max 2 decimal places).',
      ),
    description: z.string().max(500, 'Description must be 500 characters or fewer.').optional(),
    reference: z.string().max(128, 'Reference must be 128 characters or fewer.').optional(),
  })
  .superRefine((data, ctx) => {
    const dest =
      data.destinationMode === 'my_wallet'
        ? (data.toMyWalletId ?? '').trim()
        : (data.toOtherAccountId ?? '').trim();

    if (!dest) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: [data.destinationMode === 'my_wallet' ? 'toMyWalletId' : 'toOtherAccountId'],
        message:
          data.destinationMode === 'my_wallet'
            ? 'Select a destination wallet.'
            : "Enter the recipient's wallet UUID.",
      });
      return;
    }

    if (data.destinationMode === 'other_account' && !UUID_REGEX.test(dest)) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ['toOtherAccountId'],
        message: 'Enter a valid account UUID (xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx).',
      });
    }

    if (dest === data.fromAccountId) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: [data.destinationMode === 'my_wallet' ? 'toMyWalletId' : 'toOtherAccountId'],
        message: 'Destination must be different from the source wallet.',
      });
    }
  });

type TransferFormValues = z.infer<typeof transferSchema>;

interface PendingConfirmation {
  fromWallet: AccountResponse;
  toAccountId: string;
  toLabel: string;
  amount: string;
  description?: string;
  reference?: string;
  idempotencyKey: string;
}

interface TransferReceipt {
  fromWalletId: string;
  fromWalletName: string;
  currency: string;
  toAccountId: string;
  toLabel: string;
  amount: string;
  description?: string;
  reference?: string;
  idempotencyKey: string;
  latestResult: IdempotentMutationResult<TransactionResponse>;
  replayHistoryCount: number;
}

export function TransferPage() {
  const { user } = useAuth();
  const { pushToast } = useToast();
  const queryClient = useQueryClient();
  const [searchParams] = useSearchParams();
  const preselectedFromId = searchParams.get('fromAccountId') ?? '';

  const accountsQuery = useAccountsQuery();
  const { ownedWallets } = splitOwnedAndSystemAccounts(accountsQuery.data?.content ?? [], user?.id);
  const activeWallets = useMemo(
    () => ownedWallets.filter((w) => w.status === 'ACTIVE' && Boolean(w.id)),
    [ownedWallets],
  );
  const { markTransferred, markRetriedDemo } = useQuickTour(user?.id, ownedWallets);

  const confirmInFlightRef = useRef(false);
  const retryDemoInFlightRef = useRef(false);

  const [confirmation, setConfirmation] = useState<PendingConfirmation | null>(null);
  const [receipt, setReceipt] = useState<TransferReceipt | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [retryingDemo, setRetryingDemo] = useState(false);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [apiError, setApiError] = useState<LedgerApiError | null>(null);
  const [retryCountdown, setRetryCountdown] = useState(0);

  const {
    register,
    handleSubmit,
    watch,
    setValue,
    reset,
    formState: { errors },
  } = useForm<TransferFormValues>({
    resolver: zodResolver(transferSchema),
    defaultValues: {
      fromAccountId: preselectedFromId,
      destinationMode: 'my_wallet',
      toMyWalletId: '',
      toOtherAccountId: '',
      amount: '',
      description: '',
      reference: '',
    },
  });

  const fromAccountId = watch('fromAccountId');
  const destinationMode = watch('destinationMode');
  const toMyWalletId = watch('toMyWalletId') ?? '';
  const toOtherAccountId = watch('toOtherAccountId') ?? '';
  const watchedAmount = watch('amount');
  const watchedDescription = watch('description') ?? '';
  const watchedReference = watch('reference') ?? '';

  const fromWallet = activeWallets.find((w) => w.id === fromAccountId);

  const sameCurrencyOwnDestinations = useMemo(() => {
    if (!fromWallet?.currency || !fromWallet.id) {
      return [];
    }
    return activeWallets.filter(
      (w) => w.id !== fromWallet.id && w.currency === fromWallet.currency,
    );
  }, [activeWallets, fromWallet]);

  // Select default source wallet once accounts load
  useEffect(() => {
    if (activeWallets.length === 0) {
      return;
    }
    const validCurrent = activeWallets.some((w) => w.id === fromAccountId);
    if (!validCurrent) {
      const target = activeWallets.find((w) => w.id === preselectedFromId) ?? activeWallets[0];
      if (target?.id) {
        setValue('fromAccountId', target.id);
      }
    }
  }, [activeWallets, fromAccountId, preselectedFromId, setValue]);

  // Auto-select matching destination wallet when source wallet changes
  useEffect(() => {
    if (destinationMode !== 'my_wallet') {
      return;
    }
    const stillValid = sameCurrencyOwnDestinations.some((w) => w.id === toMyWalletId);
    if (!stillValid) {
      setValue('toMyWalletId', sameCurrencyOwnDestinations[0]?.id ?? '');
    }
  }, [destinationMode, sameCurrencyOwnDestinations, toMyWalletId, setValue]);

  // Preserve the exact same Idempotency-Key across retries of the identical transfer intent;
  // regenerate only if sender, recipient, amount, description, or reference changes.
  const activeDestId =
    destinationMode === 'my_wallet' ? toMyWalletId.trim() : toOtherAccountId.trim();
  const intentSignature = `${fromAccountId}|${activeDestId}|${watchedAmount.trim()}|${watchedDescription.trim()}|${watchedReference.trim()}`;
  const lastSignatureRef = useRef<string>(intentSignature);
  const intentKeyRef = useRef<string>(generateIdempotencyKey('tr'));
  if (lastSignatureRef.current !== intentSignature) {
    lastSignatureRef.current = intentSignature;
    intentKeyRef.current = generateIdempotencyKey('tr');
  }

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

  const onReviewSubmit = (values: TransferFormValues) => {
    setApiError(null);
    const source = activeWallets.find((w) => w.id === values.fromAccountId);
    const normalizedAmount = normalizeAmountString(values.amount, MAX_TRANSFER_MINOR_UNITS);
    if (!source?.id || !normalizedAmount) {
      return;
    }

    const targetId =
      values.destinationMode === 'my_wallet'
        ? (values.toMyWalletId ?? '').trim()
        : (values.toOtherAccountId ?? '').trim();

    const matchedOwnWallet = activeWallets.find((w) => w.id === targetId);
    const targetLabel = matchedOwnWallet
      ? `${matchedOwnWallet.name ?? 'Wallet'} (${matchedOwnWallet.id})`
      : targetId;

    setConfirmation({
      fromWallet: source,
      toAccountId: targetId,
      toLabel: targetLabel,
      amount: normalizedAmount,
      description: values.description?.trim() || undefined,
      reference: values.reference?.trim() || undefined,
      idempotencyKey: intentKeyRef.current,
    });
  };

  const executeTransfer = async (pending: PendingConfirmation) => {
    if (confirmInFlightRef.current || submitting) {
      return;
    }
    confirmInFlightRef.current = true;
    setSubmitting(true);
    setApiError(null);
    setConflictNotice(null);

    try {
      const result = await apiClient.transfer(
        {
          fromAccountId: pending.fromWallet.id ?? '',
          toAccountId: pending.toAccountId,
          amount: pending.amount,
          description: pending.description,
          reference: pending.reference,
        },
        pending.idempotencyKey,
        (attempt, waitSeconds) => {
          setConflictNotice(
            `Still processing on the server. Retrying automatically (attempt ${attempt}, waiting ${waitSeconds}s)...`,
          );
        },
      );

      markTransferred();
      if (result.replayed) {
        markRetriedDemo();
      }
      await queryClient.invalidateQueries({ queryKey: ['accounts', user?.id ?? 'anon'] });

      setReceipt({
        fromWalletId: pending.fromWallet.id ?? '',
        fromWalletName: pending.fromWallet.name ?? 'Sender wallet',
        currency: pending.fromWallet.currency ?? 'USD',
        toAccountId: pending.toAccountId,
        toLabel: pending.toLabel,
        amount: pending.amount,
        description: pending.description,
        reference: pending.reference,
        idempotencyKey: pending.idempotencyKey,
        latestResult: result,
        replayHistoryCount: result.replayed ? 1 : 0,
      });
      setConfirmation(null);

      if (result.replayed) {
        pushToast({
          tone: 'info',
          title: 'This request was already processed, so you were not charged twice.',
        });
      } else {
        pushToast({
          tone: 'success',
          title: 'Transfer completed',
          description: `Sent ${formatCurrencyDisplay(pending.amount, pending.fromWallet.currency ?? 'USD')}.`,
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
            detail: 'Could not complete transfer.',
            friendlyMessage:
              'Could not reach the server to complete this transfer. Retrying keeps your same safety key.',
          }),
        );
      }
    } finally {
      setConflictNotice(null);
      setSubmitting(false);
      confirmInFlightRef.current = false;
    }
  };

  const handleRetryDemo = async () => {
    if (!receipt || retryDemoInFlightRef.current || retryingDemo) {
      return;
    }
    retryDemoInFlightRef.current = true;
    setRetryingDemo(true);
    setApiError(null);
    setConflictNotice(null);

    try {
      const replayResult = await apiClient.transfer(
        {
          fromAccountId: receipt.fromWalletId,
          toAccountId: receipt.toAccountId,
          amount: receipt.amount,
          description: receipt.description,
          reference: receipt.reference,
        },
        receipt.idempotencyKey,
        (attempt, waitSeconds) => {
          setConflictNotice(
            `Still processing on the server. Retrying automatically (attempt ${attempt}, waiting ${waitSeconds}s)...`,
          );
        },
      );

      if (replayResult.replayed) {
        markRetriedDemo();
      }
      await queryClient.invalidateQueries({ queryKey: ['accounts', user?.id ?? 'anon'] });

      setReceipt((prev) =>
        prev
          ? {
              ...prev,
              latestResult: replayResult,
              replayHistoryCount: prev.replayHistoryCount + (replayResult.replayed ? 1 : 0),
            }
          : prev,
      );

      if (replayResult.replayed) {
        pushToast({
          tone: 'info',
          title: 'This request was already processed, so you were not charged twice.',
        });
      }
    } catch (err) {
      if (err instanceof LedgerApiError) {
        setApiError(err);
      }
    } finally {
      setConflictNotice(null);
      setRetryingDemo(false);
      retryDemoInFlightRef.current = false;
    }
  };

  const handleStartNewTransfer = () => {
    intentKeyRef.current = generateIdempotencyKey('tr');
    lastSignatureRef.current = '';
    setReceipt(null);
    setConfirmation(null);
    setApiError(null);
    reset({
      fromAccountId: activeWallets[0]?.id ?? '',
      destinationMode: 'my_wallet',
      toMyWalletId: '',
      toOtherAccountId: '',
      amount: '',
      description: '',
      reference: '',
    });
  };

  const refreshedSenderWallet = receipt
    ? ownedWallets.find((w) => w.id === receipt.fromWalletId)
    : undefined;

  return (
    <div className="mx-auto max-w-2xl space-y-6 px-4 py-8 sm:px-6">
      <div className="border-b border-paper-border pb-4 dark:border-charcoal-border">
        <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
          Double-entry transfer
        </p>
        <h1 className="mt-1 text-xl font-semibold tracking-tight text-paper-ink dark:text-charcoal-ink">
          Send money
        </h1>
        <p className="mt-1 text-sm text-paper-muted dark:text-charcoal-muted">
          Move test funds between your own wallets or to another person&apos;s active wallet ID.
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
            Create a wallet and add test money on your dashboard before sending a transfer.
          </p>
          <Link
            to="/app"
            className="inline-flex min-h-[44px] items-center justify-center rounded-md bg-ledger px-4 text-sm font-medium text-white hover:bg-ledger-hover dark:bg-ledger-darkAccent dark:hover:bg-ledger"
          >
            Go to dashboard
          </Link>
        </Card>
      ) : receipt ? (
        <Card className="space-y-5">
          {receipt.latestResult.replayed && (
            <div
              role="status"
              aria-live="polite"
              className="flex items-start gap-2.5 rounded-md border border-green-800/25 bg-ledger-soft p-3.5 text-sm text-ledger dark:border-emerald-800/60 dark:bg-emerald-950/30 dark:text-emerald-300"
            >
              <Check className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              <div className="space-y-1">
                <p className="font-medium">
                  This request was already processed, so you were not charged twice.
                </p>
                <p className="text-xs opacity-90">
                  Returned the original receipt (HTTP 200 · Header:{' '}
                  <code className="font-mono">Idempotent-Replayed: true</code>). Your balance
                  remained unchanged across {receipt.replayHistoryCount}{' '}
                  {receipt.replayHistoryCount === 1 ? 'replay' : 'replays'}.
                </p>
              </div>
            </div>
          )}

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

          <ApiErrorAlert error={apiError} />

          <div className="flex items-start justify-between gap-3 border-b border-paper-hairline pb-4 dark:border-charcoal-border">
            <div className="flex items-start gap-2.5">
              <span className="mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-ledger-soft text-ledger dark:bg-emerald-950/60 dark:text-emerald-400">
                <Check className="h-4 w-4" aria-hidden="true" />
              </span>
              <div>
                <h2 className="text-base font-semibold text-paper-ink dark:text-charcoal-ink">
                  Transfer posted
                </h2>
                <p className="mt-0.5 font-mono text-sm text-paper-ink tabular-figures dark:text-charcoal-ink">
                  {formatCurrencyDisplay(receipt.amount, receipt.currency)} sent
                </p>
              </div>
            </div>
            <Badge tone="balanced">{receipt.latestResult.data.status ?? 'POSTED'}</Badge>
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <div className="rounded-md border border-paper-hairline bg-paper p-3 text-xs dark:border-charcoal-border dark:bg-charcoal">
              <p className="font-medium uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
                Money out (Debit)
              </p>
              <p className="mt-1 font-medium text-paper-ink dark:text-charcoal-ink">
                {receipt.fromWalletName}
              </p>
              <p className="mt-0.5 font-mono font-semibold text-red-700 tabular-figures dark:text-red-400">
                -{formatCurrencyDisplay(receipt.amount, receipt.currency)}
              </p>
              {refreshedSenderWallet && (
                <p className="mt-1 font-mono text-[11px] text-paper-muted tabular-figures dark:text-charcoal-muted">
                  Current balance:{' '}
                  {formatCurrencyDisplay(refreshedSenderWallet.balance, receipt.currency)}
                </p>
              )}
            </div>

            <div className="rounded-md border border-paper-hairline bg-paper p-3 text-xs dark:border-charcoal-border dark:bg-charcoal">
              <p className="font-medium uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
                Money in (Credit)
              </p>
              <p className="mt-1 break-all font-medium text-paper-ink dark:text-charcoal-ink">
                {receipt.toLabel}
              </p>
              <p className="mt-0.5 font-mono font-semibold text-ledger tabular-figures dark:text-emerald-400">
                +{formatCurrencyDisplay(receipt.amount, receipt.currency)}
              </p>
            </div>
          </div>

          <dl className="grid gap-3 rounded-md border border-paper-hairline bg-paper p-3.5 text-xs sm:grid-cols-2 dark:border-charcoal-border dark:bg-charcoal">
            <div>
              <dt className="text-paper-muted dark:text-charcoal-muted">Transaction ID</dt>
              <dd className="mt-0.5 break-all font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                {receipt.latestResult.data.id}
              </dd>
            </div>
            <div>
              <dt className="text-paper-muted dark:text-charcoal-muted">Idempotency-Key</dt>
              <dd className="mt-0.5 break-all font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                {receipt.idempotencyKey}
              </dd>
            </div>
          </dl>

          {/* Retry demo box */}
          <div className="space-y-3 rounded-md border border-paper-border bg-paper-subtle p-4 dark:border-charcoal-border dark:bg-charcoal-elevated">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-1.5">
                <h3 className="text-sm font-semibold text-paper-ink dark:text-charcoal-ink">
                  Test idempotency
                </h3>
                <Tooltip
                  label="Retry demo"
                  explanation="Resends this exact JSON request with the exact same Idempotency-Key header. LedgerLock returns the original transaction instead of moving money again."
                />
              </div>
              <Button
                variant="secondary"
                size="sm"
                loading={retryingDemo}
                disabled={retryingDemo}
                onClick={() => void handleRetryDemo()}
                leftIcon={<RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
              >
                Retry demo
              </Button>
            </div>
            <p className="text-xs leading-relaxed text-paper-muted dark:text-charcoal-muted">
              Click <strong>Retry demo</strong> to send the exact same request and{' '}
              <code className="font-mono">Idempotency-Key</code> again—proving duplicate clicks or
              network retries never charge twice.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <Button onClick={handleStartNewTransfer}>Send another transfer</Button>
            {receipt.latestResult.data.id && (
              <Link
                to={`/app/transactions/${encodeURIComponent(receipt.latestResult.data.id)}`}
                className="inline-flex min-h-[44px] items-center justify-center rounded-md border border-paper-border bg-white px-4 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
              >
                Inspect receipt
              </Link>
            )}
            <Link
              to="/app"
              className="inline-flex min-h-[44px] items-center justify-center rounded-md border border-paper-border bg-white px-4 text-sm font-medium text-paper-ink transition-colors hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal-surface dark:text-charcoal-ink dark:hover:bg-charcoal-elevated"
            >
              Back to dashboard
            </Link>
          </div>
        </Card>
      ) : confirmation ? (
        <Card className="space-y-5">
          <div className="border-b border-paper-hairline pb-3 dark:border-charcoal-border">
            <p className="font-mono text-xs uppercase tracking-wider text-paper-muted dark:text-charcoal-muted">
              Step 2 of 2 · Confirmation
            </p>
            <h2 className="mt-1 text-base font-semibold text-paper-ink dark:text-charcoal-ink">
              Confirm transfer
            </h2>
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

          <p className="rounded-md border border-paper-border bg-paper p-3.5 text-sm text-paper-ink dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-ink">
            You are sending{' '}
            <strong className="font-mono tabular-figures">
              {formatCurrencyDisplay(
                confirmation.amount,
                confirmation.fromWallet.currency ?? 'USD',
              )}
            </strong>{' '}
            ({confirmation.fromWallet.currency}) from{' '}
            <strong>{confirmation.fromWallet.name}</strong> to{' '}
            <strong className="break-all">{confirmation.toLabel}</strong>.
          </p>

          <dl className="grid gap-2.5 text-xs">
            <div className="flex justify-between gap-4 border-b border-paper-hairline pb-2 dark:border-charcoal-border">
              <dt className="text-paper-muted dark:text-charcoal-muted">Idempotency-Key</dt>
              <dd className="break-all font-mono text-paper-ink tabular-figures dark:text-charcoal-ink">
                {confirmation.idempotencyKey}
              </dd>
            </div>
            {confirmation.description && (
              <div className="flex justify-between gap-4 border-b border-paper-hairline pb-2 dark:border-charcoal-border">
                <dt className="text-paper-muted dark:text-charcoal-muted">Note</dt>
                <dd className="text-paper-ink dark:text-charcoal-ink">
                  {confirmation.description}
                </dd>
              </div>
            )}
            {confirmation.reference && (
              <div className="flex justify-between gap-4 border-b border-paper-hairline pb-2 dark:border-charcoal-border">
                <dt className="text-paper-muted dark:text-charcoal-muted">Reference</dt>
                <dd className="font-mono text-paper-ink dark:text-charcoal-ink">
                  {confirmation.reference}
                </dd>
              </div>
            )}
          </dl>

          <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
            <Button
              variant="secondary"
              disabled={submitting}
              onClick={() => {
                setApiError(null);
                setConfirmation(null);
              }}
            >
              Back to edit
            </Button>
            <Button
              loading={submitting}
              disabled={submitting || retryCountdown > 0}
              onClick={() => void executeTransfer(confirmation)}
            >
              {retryCountdown > 0 ? `Try again in ${retryCountdown}s` : 'Confirm and send'}
            </Button>
          </div>
        </Card>
      ) : (
        <Card>
          <form
            onSubmit={(e) => void handleSubmit(onReviewSubmit)(e)}
            className="space-y-4"
            noValidate
          >
            <Select
              label="From wallet"
              error={errors.fromAccountId?.message}
              {...register('fromAccountId')}
            >
              {activeWallets.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.name} ({w.currency}) · Balance:{' '}
                  {formatCurrencyDisplay(w.balance, w.currency ?? 'USD')}
                </option>
              ))}
            </Select>

            {fromWallet && (
              <p className="font-mono text-xs text-paper-muted tabular-figures dark:text-charcoal-muted">
                Available in {fromWallet.name}:{' '}
                {formatCurrencyDisplay(fromWallet.balance, fromWallet.currency ?? 'USD')}
              </p>
            )}

            <fieldset className="space-y-2">
              <legend className="text-sm font-medium text-paper-ink dark:text-charcoal-ink">
                Send to
              </legend>
              <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                <label
                  className={`flex min-h-[44px] cursor-pointer items-center gap-2.5 rounded-md border px-3.5 text-xs font-medium transition-colors focus-within:ring-2 focus-within:ring-ledger ${
                    destinationMode === 'my_wallet'
                      ? 'border-ledger bg-ledger-soft text-ledger dark:border-ledger-darkAccent dark:bg-emerald-950/30 dark:text-emerald-300'
                      : 'border-paper-border bg-white text-paper-ink hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-ink'
                  }`}
                >
                  <input
                    type="radio"
                    value="my_wallet"
                    className="h-4 w-4 shrink-0 accent-ledger"
                    {...register('destinationMode')}
                  />
                  <span>One of my wallets</span>
                </label>

                <label
                  className={`flex min-h-[44px] cursor-pointer items-center gap-2.5 rounded-md border px-3.5 text-xs font-medium transition-colors focus-within:ring-2 focus-within:ring-ledger ${
                    destinationMode === 'other_account'
                      ? 'border-ledger bg-ledger-soft text-ledger dark:border-ledger-darkAccent dark:bg-emerald-950/30 dark:text-emerald-300'
                      : 'border-paper-border bg-white text-paper-ink hover:bg-paper-subtle dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-ink'
                  }`}
                >
                  <input
                    type="radio"
                    value="other_account"
                    className="h-4 w-4 shrink-0 accent-ledger"
                    {...register('destinationMode')}
                  />
                  <span>Another person&apos;s ID</span>
                </label>
              </div>
            </fieldset>

            {destinationMode === 'my_wallet' ? (
              sameCurrencyOwnDestinations.length > 0 ? (
                <Select
                  label={`Destination wallet (${fromWallet?.currency ?? 'same currency'})`}
                  error={errors.toMyWalletId?.message}
                  {...register('toMyWalletId')}
                >
                  {sameCurrencyOwnDestinations.map((w) => (
                    <option key={w.id} value={w.id}>
                      {w.name} ({w.currency}) · Balance:{' '}
                      {formatCurrencyDisplay(w.balance, w.currency ?? 'USD')}
                    </option>
                  ))}
                </Select>
              ) : (
                <div className="flex items-start gap-2 rounded-md border border-paper-border bg-paper p-3 text-xs text-paper-muted dark:border-charcoal-border dark:bg-charcoal dark:text-charcoal-muted">
                  <Info className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                  <span>
                    You only have one active {fromWallet?.currency ?? ''} wallet right now. Create a
                    second {fromWallet?.currency ?? ''} wallet on your dashboard, or choose{' '}
                    <strong>Another person&apos;s ID</strong> above.
                  </span>
                </div>
              )
            ) : (
              <Input
                label="Recipient account ID"
                type="text"
                placeholder="11111111-1111-1111-1111-111111111111"
                hint="Ask the recipient to copy their wallet ID from their Dashboard and send it to you. Both wallets must use the same currency."
                error={errors.toOtherAccountId?.message}
                className="font-mono"
                {...register('toOtherAccountId')}
              />
            )}

            <Input
              label={`Amount${fromWallet?.currency ? ` (${fromWallet.currency})` : ''}`}
              type="text"
              inputMode="decimal"
              placeholder="100.00"
              hint="Positive amount with up to 2 decimal places."
              error={errors.amount?.message}
              {...register('amount')}
            />

            <Input
              label="Note (optional)"
              type="text"
              maxLength={500}
              placeholder="Dinner split"
              error={errors.description?.message}
              {...register('description')}
            />

            <Input
              label="Reference (optional)"
              type="text"
              maxLength={128}
              placeholder="INV-104"
              error={errors.reference?.message}
              {...register('reference')}
            />

            <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
              <Link
                to="/app"
                className="inline-flex min-h-[44px] items-center rounded-md px-3 text-sm font-medium text-paper-muted hover:text-paper-ink dark:text-charcoal-muted dark:hover:text-charcoal-ink"
              >
                Cancel
              </Link>
              <Button
                type="submit"
                disabled={
                  destinationMode === 'my_wallet' && sameCurrencyOwnDestinations.length === 0
                }
              >
                Review transfer
              </Button>
            </div>
          </form>
        </Card>
      )}
    </div>
  );
}

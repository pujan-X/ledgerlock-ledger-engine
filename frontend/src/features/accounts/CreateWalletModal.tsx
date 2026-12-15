import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { apiClient, type AccountResponse } from '../../api/client';
import { LedgerApiError } from '../../api/errors';
import { ApiErrorAlert } from '../../components/ui/ApiErrorAlert';
import { Button } from '../../components/ui/Button';
import { Input } from '../../components/ui/Input';
import { Modal } from '../../components/ui/Modal';
import { Select } from '../../components/ui/Select';
import { useToast } from '../../components/ui/toastContext';
import { SUPPORTED_CURRENCIES, type SupportedCurrency } from '../../lib/money';
import { useAuth } from '../auth/authContextValue';

const createWalletSchema = z.object({
  name: z
    .string()
    .trim()
    .min(1, 'Enter a wallet name.')
    .max(120, 'Wallet name must be 120 characters or fewer.'),
  currency: z.enum(SUPPORTED_CURRENCIES, {
    errorMap: () => ({ message: 'Pick USD, EUR, INR, or GBP.' }),
  }),
});

type CreateWalletFormValues = z.infer<typeof createWalletSchema>;

interface CreateWalletModalProps {
  open: boolean;
  onClose: () => void;
  onCreated?: (account: AccountResponse) => void;
}

export function CreateWalletModal({ open, onClose, onCreated }: CreateWalletModalProps) {
  const { user } = useAuth();
  const { pushToast } = useToast();
  const queryClient = useQueryClient();
  const inFlightRef = useRef(false);
  const [apiError, setApiError] = useState<LedgerApiError | null>(null);

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<CreateWalletFormValues>({
    resolver: zodResolver(createWalletSchema),
    defaultValues: {
      name: '',
      currency: 'INR' satisfies SupportedCurrency,
    },
  });

  useEffect(() => {
    if (!open) {
      setApiError(null);
      reset();
    }
  }, [open, reset]);

  const mutation = useMutation({
    mutationFn: (values: CreateWalletFormValues) =>
      apiClient.createAccount({
        name: values.name,
        currency: values.currency,
        type: 'CUSTOMER_WALLET',
        allowOverdraft: false,
      }),
    onSuccess: async (created) => {
      await queryClient.invalidateQueries({ queryKey: ['accounts', user?.id ?? 'anon'] });
      pushToast({
        tone: 'success',
        title: `Wallet "${created.name ?? 'Wallet'}" created`,
        description: `${created.currency ?? ''} balance starts at 0.00.`,
      });
      onCreated?.(created);
      onClose();
    },
    onError: (err) => {
      if (err instanceof LedgerApiError) {
        setApiError(err);
      } else {
        setApiError(
          new LedgerApiError({
            status: 0,
            code: 'UNKNOWN_ERROR',
            title: 'Unexpected Error',
            detail: 'Could not create wallet.',
            friendlyMessage: 'Could not create wallet. Please try again.',
          }),
        );
      }
    },
    onSettled: () => {
      inFlightRef.current = false;
    },
  });

  const onSubmit = (values: CreateWalletFormValues) => {
    if (inFlightRef.current || mutation.isPending) {
      return;
    }
    inFlightRef.current = true;
    setApiError(null);
    mutation.mutate(values);
  };

  return (
    <Modal
      open={open}
      onClose={() => {
        if (!mutation.isPending) {
          onClose();
        }
      }}
      title="Create a test wallet"
      description="All wallets start at 0.00. Add fake money after creating one."
    >
      <form onSubmit={(e) => void handleSubmit(onSubmit)(e)} className="space-y-4" noValidate>
        <ApiErrorAlert error={apiError} />

        <Input
          label="Wallet name"
          placeholder="Everyday INR Wallet"
          maxLength={120}
          error={errors.name?.message}
          {...register('name')}
        />

        <Select
          label="Currency"
          hint="Transfers require matching currencies between sender and recipient."
          error={errors.currency?.message}
          {...register('currency')}
        >
          {SUPPORTED_CURRENCIES.map((code) => (
            <option key={code} value={code}>
              {code}
            </option>
          ))}
        </Select>

        <div className="flex flex-wrap items-center justify-end gap-2.5 pt-2">
          <Button variant="secondary" disabled={mutation.isPending} onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit" loading={mutation.isPending} disabled={mutation.isPending}>
            Create wallet
          </Button>
        </div>
      </form>
    </Modal>
  );
}

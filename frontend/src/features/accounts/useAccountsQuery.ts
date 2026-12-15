import { useQuery } from '@tanstack/react-query';
import { apiClient, type AccountResponse } from '../../api/client';
import { parseDecimalToScale4BigInt, formatScale4BigInt } from '../../lib/money';
import { useAuth } from '../auth/authContextValue';

export interface CurrencyTotal {
  currency: string;
  totalFormattedDecimal: string;
  walletCount: number;
}

export function useAccountsQuery() {
  const { user, isAuthenticated } = useAuth();

  return useQuery({
    queryKey: ['accounts', user?.id ?? 'anon'],
    queryFn: () => apiClient.listAccounts({ page: 0, size: 100 }),
    enabled: isAuthenticated,
    staleTime: 10_000,
  });
}

export function splitOwnedAndSystemAccounts(
  accounts: AccountResponse[],
  currentUserId?: string,
): {
  ownedWallets: AccountResponse[];
  otherAccounts: AccountResponse[];
} {
  const ownedWallets: AccountResponse[] = [];
  const otherAccounts: AccountResponse[] = [];

  for (const account of accounts) {
    const isPersonalWallet =
      account.type === 'CUSTOMER_WALLET' && (!currentUserId || account.ownerId === currentUserId);
    if (isPersonalWallet) {
      ownedWallets.push(account);
    } else {
      otherAccounts.push(account);
    }
  }

  return { ownedWallets, otherAccounts };
}

export function computeCurrencyTotals(wallets: AccountResponse[]): CurrencyTotal[] {
  const byCurrency = new Map<string, { sum: bigint; count: number }>();

  for (const wallet of wallets) {
    const currency = wallet.currency ?? 'USD';
    const current = byCurrency.get(currency) ?? { sum: 0n, count: 0 };
    current.sum += parseDecimalToScale4BigInt(wallet.balance);
    current.count += 1;
    byCurrency.set(currency, current);
  }

  return Array.from(byCurrency.entries())
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([currency, entry]) => ({
      currency,
      totalFormattedDecimal: formatScale4BigInt(entry.sum),
      walletCount: entry.count,
    }));
}

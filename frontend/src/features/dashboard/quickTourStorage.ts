import { useCallback, useEffect, useState } from 'react';
import type { AccountResponse } from '../../api/client';
import { parseDecimalToScale4BigInt } from '../../lib/money';

export interface QuickTourState {
  dismissed: boolean;
  deposited: boolean;
  transferred: boolean;
  retriedDemo: boolean;
  viewedStatement: boolean;
}

const DEFAULT_TOUR_STATE: QuickTourState = {
  dismissed: false,
  deposited: false,
  transferred: false,
  retriedDemo: false,
  viewedStatement: false,
};

function storageKey(userId?: string): string {
  return `ledgerlock_quick_tour_v1_${userId ?? 'anon'}`;
}

export function readQuickTourState(userId?: string): QuickTourState {
  if (typeof window === 'undefined') {
    return DEFAULT_TOUR_STATE;
  }
  try {
    const raw = window.localStorage.getItem(storageKey(userId));
    if (!raw) {
      return DEFAULT_TOUR_STATE;
    }
    const parsed = JSON.parse(raw) as Partial<QuickTourState>;
    return {
      dismissed: Boolean(parsed.dismissed),
      deposited: Boolean(parsed.deposited),
      transferred: Boolean(parsed.transferred),
      retriedDemo: Boolean(parsed.retriedDemo),
      viewedStatement: Boolean(parsed.viewedStatement),
    };
  } catch {
    return DEFAULT_TOUR_STATE;
  }
}

export function writeQuickTourState(
  userId: string | undefined,
  updater: (prev: QuickTourState) => QuickTourState,
): QuickTourState {
  const next = updater(readQuickTourState(userId));
  if (typeof window !== 'undefined') {
    window.localStorage.setItem(storageKey(userId), JSON.stringify(next));
  }
  return next;
}

export function useQuickTour(userId?: string, ownedWallets: AccountResponse[] = []) {
  const [state, setState] = useState<QuickTourState>(() => readQuickTourState(userId));

  useEffect(() => {
    setState(readQuickTourState(userId));
  }, [userId]);

  const hasFundedWallet = ownedWallets.some((w) => parseDecimalToScale4BigInt(w.balance) > 0n);

  const markDeposited = useCallback(() => {
    setState(writeQuickTourState(userId, (prev) => ({ ...prev, deposited: true })));
  }, [userId]);

  const markTransferred = useCallback(() => {
    setState(writeQuickTourState(userId, (prev) => ({ ...prev, transferred: true })));
  }, [userId]);

  const markRetriedDemo = useCallback(() => {
    setState(writeQuickTourState(userId, (prev) => ({ ...prev, retriedDemo: true })));
  }, [userId]);

  const markViewedStatement = useCallback(() => {
    setState(writeQuickTourState(userId, (prev) => ({ ...prev, viewedStatement: true })));
  }, [userId]);

  const dismiss = useCallback(() => {
    setState(writeQuickTourState(userId, (prev) => ({ ...prev, dismissed: true })));
  }, [userId]);

  const restore = useCallback(() => {
    setState(writeQuickTourState(userId, (prev) => ({ ...prev, dismissed: false })));
  }, [userId]);

  return {
    state: {
      ...state,
      deposited: state.deposited || hasFundedWallet,
    },
    markDeposited,
    markTransferred,
    markRetriedDemo,
    markViewedStatement,
    dismiss,
    restore,
  };
}

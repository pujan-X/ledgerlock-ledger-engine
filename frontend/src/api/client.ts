import { env } from '../config/env';
import { LedgerApiError, buildApiErrorFromPayload } from './errors';
import { isIdempotentReplayed, isValidIdempotencyKey, parseRetryAfterSeconds } from './idempotency';
import type { components } from './schema';

export type RegisterRequest = components['schemas']['RegisterRequest'];
export type RegistrationResponse = components['schemas']['RegistrationResponse'];
export type LoginRequest = components['schemas']['LoginRequest'];
export type AuthResponse = components['schemas']['AuthResponse'];
export type UserResponse = components['schemas']['UserResponse'];
export type CreateAccountRequest = Omit<
  components['schemas']['CreateAccountRequest'],
  'name' | 'currency'
> & {
  name: string;
  currency: string;
};
export type AccountResponse = components['schemas']['AccountResponse'];
export type BalanceResponse = components['schemas']['BalanceResponse'];
export type DepositRequest = Omit<components['schemas']['DepositRequest'], 'amount'> & {
  amount: string;
};
export type WithdrawalRequest = Omit<components['schemas']['WithdrawalRequest'], 'amount'> & {
  amount: string;
};
export type TransferRequest = Omit<components['schemas']['TransferRequest'], 'amount'> & {
  amount: string;
};
export type ReverseTransactionRequest = components['schemas']['ReverseTransactionRequest'];
export type TransactionResponse = components['schemas']['TransactionResponse'];
export type LedgerEntryResponse = components['schemas']['LedgerEntryResponse'];
export type AccountDiscrepancy = components['schemas']['AccountDiscrepancy'];
export type ReconciliationReportResponse = components['schemas']['ReconciliationReportResponse'];
export type AuditLogResponse = Omit<components['schemas']['AuditLogResponse'], 'payload'> & {
  payload?: Record<string, unknown>;
};
export type PageResponseAccount = components['schemas']['PageResponseAccountResponse'];
export type PageResponseLedgerEntry = components['schemas']['PageResponseLedgerEntryResponse'];
export type PageResponseReconciliation =
  components['schemas']['PageResponseReconciliationReportResponse'];
export type PageResponseAuditLog = Omit<
  components['schemas']['PageResponseAuditLogResponse'],
  'content'
> & {
  content?: AuditLogResponse[];
};

export interface IdempotentMutationResult<T> {
  data: T;
  replayed: boolean;
}

export interface PageQueryParams {
  page?: number;
  size?: number;
  sort?: string[];
}

export interface AuditQueryParams extends PageQueryParams {
  entity?: string;
  entityId?: string;
  requestId?: string;
}

export interface StorageAdapter {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

export interface ApiClientConfig {
  baseUrl?: string;
  fetchFn?: typeof fetch;
  storage?: StorageAdapter;
  coldStartThresholdMs?: number;
  maxConflictRetries?: number;
  sleepFn?: (ms: number) => Promise<void>;
  onColdStartChange?: (active: boolean) => void;
  onSessionExpired?: () => void;
}

const REFRESH_TOKEN_STORAGE_KEY = 'ledgerlock_refresh_token';

function defaultStorage(): StorageAdapter {
  if (typeof window !== 'undefined') {
    return window.sessionStorage;
  }
  const map = new Map<string, string>();
  return {
    getItem: (key) => map.get(key) ?? null,
    setItem: (key, value) => {
      map.set(key, value);
    },
    removeItem: (key) => {
      map.delete(key);
    },
  };
}

function defaultSleep(ms: number): Promise<void> {
  return new Promise((resolve) => {
    setTimeout(resolve, ms);
  });
}

function buildQueryString(params: Record<string, string | number | string[] | undefined>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === '') {
      continue;
    }
    if (Array.isArray(value)) {
      for (const item of value) {
        search.append(key, item);
      }
    } else {
      search.set(key, String(value));
    }
  }
  const encoded = search.toString();
  return encoded ? `?${encoded}` : '';
}

async function parseResponseBody(
  response: Response,
): Promise<{ json: unknown; text: string | undefined }> {
  const text = await response.text();
  if (!text) {
    return { json: null, text: undefined };
  }
  try {
    return { json: JSON.parse(text) as unknown, text };
  } catch {
    return { json: null, text };
  }
}

export function createApiClient(config: ApiClientConfig = {}) {
  const baseUrl = (config.baseUrl ?? env.apiBaseUrl).replace(/\/+$/, '');
  const fetchFn: typeof fetch = config.fetchFn ?? ((input, init) => fetch(input, init));
  const storage = config.storage ?? defaultStorage();
  const coldStartThresholdMs = config.coldStartThresholdMs ?? 3000;
  const maxConflictRetries = config.maxConflictRetries ?? 2;
  const sleepFn = config.sleepFn ?? defaultSleep;

  // Access token is kept strictly in memory (never written to localStorage/sessionStorage/URLs).
  let accessToken: string | null = null;
  let inFlightRefresh: Promise<AuthResponse> | null = null;
  let activeColdWatchRequests = 0;
  let coldStartVisible = false;
  const coldStartListeners = new Set<(active: boolean) => void>();
  const sessionExpiredListeners = new Set<() => void>();

  if (config.onColdStartChange) {
    coldStartListeners.add(config.onColdStartChange);
  }
  if (config.onSessionExpired) {
    sessionExpiredListeners.add(config.onSessionExpired);
  }

  function notifyColdStart(next: boolean): void {
    if (coldStartVisible === next) {
      return;
    }
    coldStartVisible = next;
    for (const listener of coldStartListeners) {
      listener(next);
    }
  }

  function notifySessionExpired(): void {
    for (const listener of sessionExpiredListeners) {
      listener();
    }
  }

  function clearTokens(): void {
    accessToken = null;
    storage.removeItem(REFRESH_TOKEN_STORAGE_KEY);
  }

  function storeSession(auth: AuthResponse): void {
    accessToken = auth.accessToken ?? null;
    // Refresh token stored in sessionStorage only (documented trade-off: backend returns it in JSON body).
    if (auth.refreshToken) {
      storage.setItem(REFRESH_TOKEN_STORAGE_KEY, auth.refreshToken);
    }
  }

  function hasRefreshToken(): boolean {
    const token = storage.getItem(REFRESH_TOKEN_STORAGE_KEY);
    return typeof token === 'string' && token.length > 0;
  }

  async function runFetchWithColdStart<T>(fn: () => Promise<T>): Promise<T> {
    activeColdWatchRequests += 1;
    const timer = setTimeout(() => {
      if (activeColdWatchRequests > 0) {
        notifyColdStart(true);
      }
    }, coldStartThresholdMs);

    try {
      return await fn();
    } finally {
      clearTimeout(timer);
      activeColdWatchRequests = Math.max(0, activeColdWatchRequests - 1);
      if (activeColdWatchRequests === 0) {
        notifyColdStart(false);
      }
    }
  }

  async function executeRawFetch(
    path: string,
    init: RequestInit,
    canRetryGatewayColdStart: boolean,
  ): Promise<Response> {
    const url = `${baseUrl}${path}`;
    const attemptFetch = async (attempt: number): Promise<Response> => {
      try {
        const res = await fetchFn(url, init);
        if (
          canRetryGatewayColdStart &&
          attempt === 0 &&
          (res.status === 502 || res.status === 503 || res.status === 504)
        ) {
          await sleepFn(1200);
          return await attemptFetch(1);
        }
        return res;
      } catch (err) {
        if (canRetryGatewayColdStart && attempt === 0) {
          await sleepFn(1200);
          return await attemptFetch(1);
        }
        throw new LedgerApiError({
          status: 0,
          code: 'NETWORK_ERROR',
          title: 'Network Error',
          detail: err instanceof Error ? err.message : 'Network request failed',
          friendlyMessage:
            'Could not reach the LedgerLock server. Check your connection and try again.',
        });
      }
    };

    return runFetchWithColdStart(() => attemptFetch(0));
  }

  /**
   * Single-flight refresh lock: parallel callers share one /auth/refresh request
   * so rotating refresh tokens are never reused concurrently.
   */
  async function refreshSession(): Promise<AuthResponse> {
    if (inFlightRefresh) {
      return inFlightRefresh;
    }

    const storedRefresh = storage.getItem(REFRESH_TOKEN_STORAGE_KEY);
    if (!storedRefresh) {
      clearTokens();
      notifySessionExpired();
      throw new LedgerApiError({
        status: 401,
        code: 'UNAUTHORIZED',
        title: 'Unauthorized',
        detail: 'No active session found',
        friendlyMessage: 'Your session ended. Please sign in again.',
      });
    }

    const promise = (async (): Promise<AuthResponse> => {
      try {
        const response = await executeRawFetch(
          '/api/v1/auth/refresh',
          {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              Accept: 'application/json, application/problem+json',
            },
            body: JSON.stringify({ refreshToken: storedRefresh }),
          },
          true,
        );

        const parsed = await parseResponseBody(response);
        if (!response.ok) {
          clearTokens();
          notifySessionExpired();
          throw buildApiErrorFromPayload(
            response.status,
            parsed.json,
            parseRetryAfterSeconds(response.headers.get('Retry-After')),
            {
              isPublicEndpoint: true,
              fallbackDetail: parsed.text,
            },
          );
        }

        const auth = parsed.json as AuthResponse;
        storeSession(auth);
        return auth;
      } finally {
        inFlightRefresh = null;
      }
    })();

    inFlightRefresh = promise;
    return promise;
  }

  interface InternalRequestOptions {
    method?: string;
    body?: unknown;
    auth?: boolean;
    idempotencyKey?: string;
    onConflictRetry?: (attempt: number, waitSeconds: number) => void;
  }

  async function requestWithMetadata(
    path: string,
    options: InternalRequestOptions = {},
  ): Promise<{ data: unknown; headers: Headers; status: number }> {
    const method = options.method ?? 'GET';
    const requiresAuth = options.auth ?? true;

    if (options.idempotencyKey !== undefined && !isValidIdempotencyKey(options.idempotencyKey)) {
      throw new LedgerApiError({
        status: 400,
        code: 'INVALID_IDEMPOTENCY_KEY',
        title: 'Bad Request',
        detail: 'Idempotency-Key must match ^[A-Za-z0-9_-]{3,64}$',
        friendlyMessage:
          'The request safety key had an invalid format. Please start the request again.',
      });
    }

    const buildHeaders = (tokenOverride?: string | null): Headers => {
      const headers = new Headers();
      headers.set('Accept', 'application/json, application/problem+json');
      if (options.body !== undefined) {
        headers.set('Content-Type', 'application/json');
      }
      if (options.idempotencyKey) {
        headers.set('Idempotency-Key', options.idempotencyKey);
      }
      const activeToken = tokenOverride === undefined ? accessToken : tokenOverride;
      if (requiresAuth && activeToken) {
        headers.set('Authorization', `Bearer ${activeToken}`);
      }
      return headers;
    };

    const sendOnce = async (
      tokenOverride?: string | null,
      conflictAttempt = 0,
      hasRetriedRefresh = false,
    ): Promise<{ data: unknown; headers: Headers; status: number }> => {
      const canRetryGateway = method === 'GET' || Boolean(options.idempotencyKey);
      const response = await executeRawFetch(
        path,
        {
          method,
          headers: buildHeaders(tokenOverride),
          body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
        },
        canRetryGateway,
      );

      if (response.status === 401 && requiresAuth && !hasRetriedRefresh && hasRefreshToken()) {
        const refreshed = await refreshSession();
        return sendOnce(refreshed.accessToken, conflictAttempt, true);
      }

      if (response.status === 204) {
        return {
          data: undefined,
          headers: response.headers,
          status: response.status,
        };
      }

      const parsed = await parseResponseBody(response);

      if (
        response.status === 409 &&
        options.idempotencyKey &&
        conflictAttempt < maxConflictRetries
      ) {
        const errorObj = buildApiErrorFromPayload(
          response.status,
          parsed.json,
          parseRetryAfterSeconds(response.headers.get('Retry-After')),
        );
        if (
          errorObj.code === 'IDEMPOTENCY_IN_PROGRESS' ||
          errorObj.code === 'IDEMPOTENCY_CONFLICT'
        ) {
          const waitSeconds = Math.min(errorObj.retryAfterSeconds ?? 1, 5);
          options.onConflictRetry?.(conflictAttempt + 1, waitSeconds);
          await sleepFn(waitSeconds * 1000);
          return sendOnce(tokenOverride, conflictAttempt + 1, hasRetriedRefresh);
        }
      }

      if (!response.ok) {
        if (response.status === 401 && requiresAuth) {
          clearTokens();
          notifySessionExpired();
        }
        throw buildApiErrorFromPayload(
          response.status,
          parsed.json,
          parseRetryAfterSeconds(response.headers.get('Retry-After')),
          {
            isPublicEndpoint: !requiresAuth,
            fallbackDetail: parsed.text,
          },
        );
      }

      return {
        data: parsed.json,
        headers: response.headers,
        status: response.status,
      };
    };

    // If an authenticated call fires before in-memory token was populated (e.g., on page reload),
    // obtain a fresh access token via single-flight refresh first.
    if (requiresAuth && !accessToken && hasRefreshToken()) {
      const refreshed = await refreshSession();
      return sendOnce(refreshed.accessToken, 0, true);
    }

    return sendOnce();
  }

  async function request(path: string, options: InternalRequestOptions = {}): Promise<unknown> {
    const result = await requestWithMetadata(path, options);
    return result.data;
  }

  return {
    getAccessToken: () => accessToken,
    hasRefreshToken,
    clearSession: clearTokens,

    subscribeColdStart(listener: (active: boolean) => void): () => void {
      coldStartListeners.add(listener);
      listener(coldStartVisible);
      return () => {
        coldStartListeners.delete(listener);
      };
    },

    subscribeSessionExpired(listener: () => void): () => void {
      sessionExpiredListeners.add(listener);
      return () => {
        sessionExpiredListeners.delete(listener);
      };
    },

    async register(body: RegisterRequest): Promise<RegistrationResponse> {
      return (await request('/api/v1/auth/register', {
        method: 'POST',
        body,
        auth: false,
      })) as RegistrationResponse;
    },

    async login(body: LoginRequest): Promise<AuthResponse> {
      const auth = (await request('/api/v1/auth/login', {
        method: 'POST',
        body,
        auth: false,
      })) as AuthResponse;
      storeSession(auth);
      return auth;
    },

    refreshSession,

    async logout(): Promise<void> {
      const storedRefresh = storage.getItem(REFRESH_TOKEN_STORAGE_KEY);
      clearTokens();
      if (!storedRefresh) {
        return;
      }
      try {
        await request('/api/v1/auth/logout', {
          method: 'POST',
          body: { refreshToken: storedRefresh },
          auth: false,
        });
      } catch {
        // Local tokens are already wiped; ignore remote revocation network errors on logout.
      }
    },

    async listAccounts(params: PageQueryParams = {}): Promise<PageResponseAccount> {
      const qs = buildQueryString({
        page: params.page,
        size: params.size,
        sort: params.sort,
      });
      return (await request(`/api/v1/accounts${qs}`)) as PageResponseAccount;
    },

    async getAccount(id: string): Promise<AccountResponse> {
      return (await request(`/api/v1/accounts/${encodeURIComponent(id)}`)) as AccountResponse;
    },

    async createAccount(body: CreateAccountRequest): Promise<AccountResponse> {
      return (await request('/api/v1/accounts', {
        method: 'POST',
        body,
      })) as AccountResponse;
    },

    async getAccountEntries(
      id: string,
      params: PageQueryParams = {},
    ): Promise<PageResponseLedgerEntry> {
      const qs = buildQueryString({
        page: params.page,
        size: params.size,
        sort: params.sort,
      });
      return (await request(
        `/api/v1/accounts/${encodeURIComponent(id)}/entries${qs}`,
      )) as PageResponseLedgerEntry;
    },

    async getAccountBalance(
      id: string,
      mode: 'cached' | 'computed' = 'cached',
    ): Promise<BalanceResponse> {
      const qs = buildQueryString({ mode });
      return (await request(
        `/api/v1/accounts/${encodeURIComponent(id)}/balance${qs}`,
      )) as BalanceResponse;
    },

    async deposit(
      body: DepositRequest,
      idempotencyKey: string,
      onConflictRetry?: (attempt: number, waitSeconds: number) => void,
    ): Promise<IdempotentMutationResult<TransactionResponse>> {
      const res = await requestWithMetadata('/api/v1/deposits', {
        method: 'POST',
        body,
        idempotencyKey,
        onConflictRetry,
      });
      return {
        data: res.data as TransactionResponse,
        replayed: res.status === 200 || isIdempotentReplayed(res.headers),
      };
    },

    async withdrawal(
      body: WithdrawalRequest,
      idempotencyKey: string,
      onConflictRetry?: (attempt: number, waitSeconds: number) => void,
    ): Promise<IdempotentMutationResult<TransactionResponse>> {
      const res = await requestWithMetadata('/api/v1/withdrawals', {
        method: 'POST',
        body,
        idempotencyKey,
        onConflictRetry,
      });
      return {
        data: res.data as TransactionResponse,
        replayed: res.status === 200 || isIdempotentReplayed(res.headers),
      };
    },

    async transfer(
      body: TransferRequest,
      idempotencyKey: string,
      onConflictRetry?: (attempt: number, waitSeconds: number) => void,
    ): Promise<IdempotentMutationResult<TransactionResponse>> {
      const res = await requestWithMetadata('/api/v1/transfers', {
        method: 'POST',
        body,
        idempotencyKey,
        onConflictRetry,
      });
      return {
        data: res.data as TransactionResponse,
        replayed: res.status === 200 || isIdempotentReplayed(res.headers),
      };
    },

    async reverseTransaction(
      id: string,
      body: ReverseTransactionRequest | undefined,
      idempotencyKey: string,
      onConflictRetry?: (attempt: number, waitSeconds: number) => void,
    ): Promise<IdempotentMutationResult<TransactionResponse>> {
      const res = await requestWithMetadata(
        `/api/v1/transactions/${encodeURIComponent(id)}/reverse`,
        {
          method: 'POST',
          body: body ?? {},
          idempotencyKey,
          onConflictRetry,
        },
      );
      return {
        data: res.data as TransactionResponse,
        replayed: res.status === 200 || isIdempotentReplayed(res.headers),
      };
    },

    async getTransaction(id: string): Promise<TransactionResponse> {
      return (await request(
        `/api/v1/transactions/${encodeURIComponent(id)}`,
      )) as TransactionResponse;
    },

    async runReconciliation(): Promise<ReconciliationReportResponse> {
      return (await request('/api/v1/admin/reconciliation/run', {
        method: 'POST',
      })) as ReconciliationReportResponse;
    },

    async getLatestReport(): Promise<ReconciliationReportResponse> {
      return (await request('/api/v1/admin/reconciliation/report')) as ReconciliationReportResponse;
    },

    async listReports(params: PageQueryParams = {}): Promise<PageResponseReconciliation> {
      const qs = buildQueryString({
        page: params.page,
        size: params.size,
        sort: params.sort,
      });
      return (await request(
        `/api/v1/admin/reconciliation/reports${qs}`,
      )) as PageResponseReconciliation;
    },

    async queryAuditLog(params: AuditQueryParams = {}): Promise<PageResponseAuditLog> {
      const qs = buildQueryString({
        entity: params.entity,
        entityId: params.entityId,
        requestId: params.requestId,
        page: params.page,
        size: params.size,
        sort: params.sort,
      });
      return (await request(`/api/v1/admin/audit${qs}`)) as PageResponseAuditLog;
    },
  };
}

export type ApiClient = ReturnType<typeof createApiClient>;
export const apiClient = createApiClient();

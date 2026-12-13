import { describe, expect, it, vi } from 'vitest';
import { createApiClient, type StorageAdapter } from '../api/client';
import { LedgerApiError } from '../api/errors';

function createMemoryStorage(initial: Record<string, string> = {}): StorageAdapter {
  const store = new Map<string, string>(Object.entries(initial));
  return {
    getItem: (key) => store.get(key) ?? null,
    setItem: (key, value) => {
      store.set(key, value);
    },
    removeItem: (key) => {
      store.delete(key);
    },
  };
}

function jsonResponse(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(body === null ? null : JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': 'application/json',
      ...headers,
    },
  });
}

function getRequestUrl(input: RequestInfo | URL): string {
  if (typeof input === 'string') {
    return input;
  }
  if (input instanceof URL) {
    return input.toString();
  }
  return input.url;
}

describe('API client token storage, single-flight refresh, and idempotency', () => {
  it('stores accessToken in memory only and queues parallel 401 calls behind a single refresh', async () => {
    const storage = createMemoryStorage();
    let refreshCount = 0;
    let accountsAttempt = 0;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = getRequestUrl(input);
      if (url.endsWith('/api/v1/auth/login')) {
        return jsonResponse({
          tokenType: 'Bearer',
          accessToken: 'access-1',
          expiresInSeconds: 900,
          refreshToken: 'refresh-1',
          user: {
            id: 'user-1',
            email: 'alice@example.com',
            fullName: 'Alice',
            roles: ['CUSTOMER'],
            createdAt: '2026-12-13T10:00:00Z',
          },
        });
      }

      if (url.endsWith('/api/v1/auth/refresh')) {
        refreshCount += 1;
        expect(init?.body).toBe(JSON.stringify({ refreshToken: 'refresh-1' }));
        // Simulate slight network latency so parallel 401s queue up cleanly
        await new Promise((resolve) => setTimeout(resolve, 15));
        return jsonResponse({
          tokenType: 'Bearer',
          accessToken: 'access-2',
          expiresInSeconds: 900,
          refreshToken: 'refresh-2',
          user: {
            id: 'user-1',
            email: 'alice@example.com',
            fullName: 'Alice',
            roles: ['CUSTOMER'],
            createdAt: '2026-12-13T10:00:00Z',
          },
        });
      }

      if (url.includes('/api/v1/accounts')) {
        const authHeader = new Headers(init?.headers).get('Authorization');
        accountsAttempt += 1;
        if (authHeader === 'Bearer access-1') {
          return jsonResponse({ code: 'UNAUTHORIZED', detail: 'Expired' }, 401);
        }
        expect(authHeader).toBe('Bearer access-2');
        return jsonResponse({
          content: [],
          page: 0,
          size: 20,
          totalElements: 0,
          totalPages: 0,
          last: true,
        });
      }

      throw new Error(`Unexpected URL: ${url}`);
    });

    const client = createApiClient({ fetchFn: fetchMock, storage });
    await client.login({ email: 'alice@example.com', password: 'StrongPassword#2026' });

    expect(client.getAccessToken()).toBe('access-1');
    expect(storage.getItem('ledgerlock_refresh_token')).toBe('refresh-1');

    // Fire 3 concurrent requests with stale access-1 token -> must execute only ONE /auth/refresh
    const results = await Promise.all([
      client.listAccounts(),
      client.listAccounts(),
      client.listAccounts(),
    ]);

    expect(results).toHaveLength(3);
    expect(refreshCount).toBe(1);
    expect(accountsAttempt).toBe(6);
    expect(client.getAccessToken()).toBe('access-2');
    expect(storage.getItem('ledgerlock_refresh_token')).toBe('refresh-2');
  });

  it('clears tokens and triggers onSessionExpired when refresh fails', async () => {
    const storage = createMemoryStorage({ ledgerlock_refresh_token: 'revoked-refresh' });
    const onSessionExpired = vi.fn();

    const fetchMock = vi.fn<typeof fetch>((input) => {
      const url = getRequestUrl(input);
      if (url.endsWith('/api/v1/auth/refresh')) {
        return Promise.resolve(
          jsonResponse(
            { code: 'UNAUTHORIZED', detail: 'Refresh token reused', requestId: 'req-rev' },
            401,
          ),
        );
      }
      throw new Error(`Unexpected URL: ${url}`);
    });

    const client = createApiClient({ fetchFn: fetchMock, storage, onSessionExpired });
    await expect(client.listAccounts()).rejects.toBeInstanceOf(LedgerApiError);
    expect(onSessionExpired).toHaveBeenCalledTimes(1);
    expect(storage.getItem('ledgerlock_refresh_token')).toBeNull();
    expect(client.getAccessToken()).toBeNull();
  });

  it('rejects invalid Idempotency-Key, detects Idempotent-Replayed, and auto-retries 409', async () => {
    const storage = createMemoryStorage({ ledgerlock_refresh_token: 'refresh-ok' });
    let transferCalls = 0;
    const retryEvents: Array<{ attempt: number; waitSeconds: number }> = [];

    const txSample = {
      id: 'tx-1',
      idempotencyKey: 'key-retry-001',
      type: 'TRANSFER',
      status: 'POSTED',
      createdAt: '2026-12-13T10:00:00Z',
      entries: [],
    };

    const fetchMock = vi.fn<typeof fetch>((input, init) => {
      const url = getRequestUrl(input);
      if (url.endsWith('/api/v1/auth/refresh')) {
        return Promise.resolve(
          jsonResponse({
            tokenType: 'Bearer',
            accessToken: 'access-ok',
            expiresInSeconds: 900,
            refreshToken: 'refresh-2',
            user: {
              id: 'u1',
              email: 'u@example.com',
              fullName: 'User',
              roles: ['CUSTOMER'],
              createdAt: '2026-12-13T10:00:00Z',
            },
          }),
        );
      }

      if (url.endsWith('/api/v1/transfers')) {
        transferCalls += 1;
        expect(new Headers(init?.headers).get('Idempotency-Key')).toBe('key-retry-001');
        if (transferCalls === 1) {
          return Promise.resolve(
            jsonResponse(
              { code: 'IDEMPOTENCY_IN_PROGRESS', detail: 'Still running', requestId: 'req-409' },
              409,
              { 'Retry-After': '1' },
            ),
          );
        }
        if (transferCalls === 2) {
          return Promise.resolve(jsonResponse(txSample, 201));
        }
        return Promise.resolve(jsonResponse(txSample, 200, { 'Idempotent-Replayed': 'true' }));
      }
      throw new Error(`Unexpected URL: ${url}`);
    });

    const client = createApiClient({
      fetchFn: fetchMock,
      storage,
      sleepFn: () => Promise.resolve(),
    });

    await expect(
      client.transfer({ fromAccountId: 'a', toAccountId: 'b', amount: '10.00' }, 'bad key!'),
    ).rejects.toMatchObject({ code: 'INVALID_IDEMPOTENCY_KEY' });

    const first = await client.transfer(
      { fromAccountId: 'a', toAccountId: 'b', amount: '10.00' },
      'key-retry-001',
      (attempt, waitSeconds) => retryEvents.push({ attempt, waitSeconds }),
    );
    expect(retryEvents).toEqual([{ attempt: 1, waitSeconds: 1 }]);
    expect(first.replayed).toBe(false);
    expect(first.data.id).toBe('tx-1');

    const replay = await client.transfer(
      { fromAccountId: 'a', toAccountId: 'b', amount: '10.00' },
      'key-retry-001',
    );
    expect(replay.replayed).toBe(true);
    expect(replay.data.id).toBe('tx-1');
  });

  it('emits cold-start banner events when request exceeds threshold', async () => {
    const events: boolean[] = [];
    const fetchMock = vi.fn<typeof fetch>(async () => {
      await new Promise((resolve) => setTimeout(resolve, 60));
      return jsonResponse({ status: 'ACCEPTED', message: 'Check sign in' }, 202);
    });

    const client = createApiClient({
      fetchFn: fetchMock,
      coldStartThresholdMs: 20,
      onColdStartChange: (active) => events.push(active),
    });

    await client.register({
      email: 'slow@example.com',
      fullName: 'Slow User',
      password: 'Very-Safe-Password#2026',
    });

    expect(events).toEqual([true, false]);
  });
});

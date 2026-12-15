import { describe, expect, it } from 'vitest';
import { buildApiErrorFromPayload, mapErrorCodeToMessage } from '../api/errors';

describe('RFC 7807 error mapping', () => {
  it('maps core ledger, idempotency, and reversal error codes to friendly text', () => {
    expect(mapErrorCodeToMessage('INSUFFICIENT_FUNDS')).toContain("doesn't have enough money");
    expect(mapErrorCodeToMessage('IDEMPOTENCY_KEY_REUSED')).toContain('different amount or wallet');
    expect(mapErrorCodeToMessage('IDEMPOTENCY_CONFLICT')).toContain('Retrying automatically');
    expect(mapErrorCodeToMessage('IDEMPOTENCY_IN_PROGRESS')).toContain('Retrying automatically');
    expect(mapErrorCodeToMessage('TRANSACTION_ALREADY_REVERSED')).toContain(
      'already been reversed',
    );
    expect(mapErrorCodeToMessage('UNAUTHORIZED')).toContain('15 minutes');
  });

  it('includes Retry-After countdown for RATE_LIMITED', () => {
    const err = buildApiErrorFromPayload(
      429,
      {
        code: 'RATE_LIMITED',
        title: 'Too Many Requests',
        detail: 'Rate limit exceeded',
        requestId: 'req-rate-429',
      },
      42,
    );

    expect(err.status).toBe(429);
    expect(err.code).toBe('RATE_LIMITED');
    expect(err.retryAfterSeconds).toBe(42);
    expect(err.friendlyMessage).toBe('Too many attempts, try again in 42s.');
    expect(err.requestId).toBe('req-rate-429');
  });

  it('preserves requestId and field validation errors from ProblemDetail', () => {
    const err = buildApiErrorFromPayload(400, {
      title: 'Validation Error',
      detail: 'Request validation failed',
      code: 'VALIDATION_ERROR',
      requestId: 'req-abc-123',
      errors: {
        email: 'Email must be valid',
        password: 'Password must be at least 12 characters',
      },
    });

    expect(err.requestId).toBe('req-abc-123');
    expect(err.fieldErrors).toEqual({
      email: 'Email must be valid',
      password: 'Password must be at least 12 characters',
    });
  });

  it('maps 403 on public endpoints or CORS rejections to a clear CORS guidance message', () => {
    const publicErr = buildApiErrorFromPayload(403, null, undefined, {
      isPublicEndpoint: true,
      fallbackDetail: 'Invalid CORS request',
    });

    expect(publicErr.code).toBe('CORS_REJECTED');
    expect(publicErr.detail).toBe('Invalid CORS request');
    expect(publicErr.friendlyMessage).toContain('CORS_ALLOWED_ORIGINS');
    expect(publicErr.friendlyMessage).not.toContain("don't have permission");

    const protectedErr = buildApiErrorFromPayload(403, {
      code: 'FORBIDDEN',
      detail: 'Access denied',
      requestId: 'req-403-auth',
    });
    expect(protectedErr.code).toBe('FORBIDDEN');
    expect(protectedErr.friendlyMessage).toContain("don't have permission");
  });
});

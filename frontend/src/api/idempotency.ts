export const IDEMPOTENCY_KEY_REGEX = /^[A-Za-z0-9_-]{3,64}$/;

export function isValidIdempotencyKey(key: string): boolean {
  return IDEMPOTENCY_KEY_REGEX.test(key);
}

/**
 * Generates a backend-compatible caller-scoped Idempotency-Key (3-64 chars, [A-Za-z0-9_-]).
 */
export function generateIdempotencyKey(prefix = 'req'): string {
  const cleanPrefix = prefix.replace(/[^A-Za-z0-9_-]/g, '').slice(0, 12) || 'req';
  const uuid =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID()
      : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`;
  return `${cleanPrefix}-${uuid}`.slice(0, 64);
}

export function isIdempotentReplayed(headers: Headers): boolean {
  return headers.get('Idempotent-Replayed')?.toLowerCase() === 'true';
}

export function parseRetryAfterSeconds(headerValue: string | null): number | undefined {
  if (!headerValue) {
    return undefined;
  }
  const trimmed = headerValue.trim();
  if (/^\d+$/.test(trimmed)) {
    const parsed = Number.parseInt(trimmed, 10);
    return Number.isFinite(parsed) && parsed > 0 ? parsed : undefined;
  }
  const dateMs = Date.parse(trimmed);
  if (!Number.isNaN(dateMs)) {
    const deltaSeconds = Math.ceil((dateMs - Date.now()) / 1000);
    return deltaSeconds > 0 ? deltaSeconds : 1;
  }
  return undefined;
}

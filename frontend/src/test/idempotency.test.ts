import { describe, expect, it } from 'vitest';
import {
  IDEMPOTENCY_KEY_REGEX,
  generateIdempotencyKey,
  isIdempotentReplayed,
  isValidIdempotencyKey,
  parseRetryAfterSeconds,
} from '../api/idempotency';

describe('idempotency helpers', () => {
  it('generates unique keys matching backend regex ^[A-Za-z0-9_-]{3,64}$', () => {
    const keys = new Set<string>();
    for (let i = 0; i < 20; i += 1) {
      const key = generateIdempotencyKey('tx');
      expect(key).toMatch(IDEMPOTENCY_KEY_REGEX);
      expect(isValidIdempotencyKey(key)).toBe(true);
      keys.add(key);
    }
    expect(keys.size).toBe(20);
  });

  it('validates allowed and disallowed idempotency keys', () => {
    expect(isValidIdempotencyKey('abc')).toBe(true);
    expect(isValidIdempotencyKey('dep_2026-12-13_01')).toBe(true);
    expect(isValidIdempotencyKey('ab')).toBe(false);
    expect(isValidIdempotencyKey('a'.repeat(65))).toBe(false);
    expect(isValidIdempotencyKey('invalid key with spaces!')).toBe(false);
  });

  it('reads Idempotent-Replayed header cleanly', () => {
    expect(isIdempotentReplayed(new Headers({ 'Idempotent-Replayed': 'true' }))).toBe(true);
    expect(isIdempotentReplayed(new Headers({ 'idempotent-replayed': 'TRUE' }))).toBe(true);
    expect(isIdempotentReplayed(new Headers({ 'Idempotent-Replayed': 'false' }))).toBe(false);
    expect(isIdempotentReplayed(new Headers())).toBe(false);
  });

  it('parses Retry-After seconds', () => {
    expect(parseRetryAfterSeconds('42')).toBe(42);
    expect(parseRetryAfterSeconds('0')).toBeUndefined();
    expect(parseRetryAfterSeconds(null)).toBeUndefined();
    const futureIso = new Date(Date.now() + 10_000).toUTCString();
    const parsedDate = parseRetryAfterSeconds(futureIso);
    expect(parsedDate).toBeGreaterThanOrEqual(8);
  });
});
